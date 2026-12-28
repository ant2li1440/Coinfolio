package com.coinfolio.portfolio

import android.view.View
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * A wallet and the portfolios on the wallet's page: once it is read, what was found and a button that adds it to the
 * open portfolio; the coins its owner leaves out; the question about the coins the portfolio records already; the
 * wallet moved to another portfolio, taken to the open one or counted in none.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletCountingTest : WalletsTestBase() {
    private val wallet get() = repository.state.value.wallets.first()

    /** A MetaMask read: 1.75 ETH on two networks and 12 ARB without a price; Base does not answer. */
    private fun metamask(): View {
        follow(EVM, "", Wallet.METAMASK)
        page()
        answer()
        return page()
    }

    private fun button(root: View, title: String) =
        UiNodes.all(root, whole = true).firstOrNull { it.description == title }

    private fun note() = screen.homeRows().first().line.date

    @Test fun aWalletFoundIsAddedToTheOpenPortfolioByItsMainButton() {
        follow(EVM, "", Wallet.METAMASK)
        val unread = page()
        assertTrue(texts(unread).contains("Кошелёк пока не входит ни в один портфель."))
        assertFalse("Nothing is found yet", button(unread, ADD)!!.enabled)
        assertFalse(texts(unread).any { it.contains("Адресов:") })
        answer()

        val root = page()
        val found = "Адресов: 1 · монет: 3 · сетей прочитано: 3 из 9"
        assertTrue(texts(root).toString(), texts(root).any { it.endsWith("\n$found") })
        assertTrue(texts(root).any { it.startsWith("Стоимость отмеченных ниже монет войдёт в стоимость портфеля.") })
        assertTrue(note(), note().endsWith(" · не в портфеле"))
        assertTrue(button(root, ADD)!!.enabled)
        val drawn = redraws
        tap(root, ADD)

        assertEquals(WalletPlace(null), wallet.place)
        assertTrue("The page is drawn again", redraws > drawn)
        val counted = shown()
        assertTrue(counted.toString(), counted.contains("Считается в портфеле «Основной»."))
        assertFalse(counted.contains(ADD))
        assertTrue(counted.any { it.startsWith("Монеты, пришедшие с Binance и OKX этого портфеля, сохраняют цену") })
        assertEquals("обновлено ${ExchangesScreen.clock(AT)} · прочитаны не все сети", note())
    }

    /** Before the records are loaded nothing can be said of what they hold: the owner is told to wait. */
    @Test fun aWalletIsNotAddedBeforeTheRecordsAreLoaded() {
        val root = metamask()
        host.portfolio.loaded = false
        tap(root, ADD)
        assertNull(wallet.place)
    }

    /** A coin is marked or not by a tap on its row, before the wallet is added and after. */
    @Test fun aCoinIsLeftOutOfThePortfolioByATapOnItsRow() {
        metamask()
        val ether = "ETH, Arbitrum: ${Formats.quantity(0.5)}, ${Formats.money(0.5 * ETH_USD)}"
        compose.onNode(hasContentDescription(ether)).assertIsOn()
        tap(page(), ether)
        assertEquals(setOf("ARBITRUM:"), wallet.left)
        page()
        compose.onNode(hasContentDescription(ether)).assertIsOff()
        tap(page(), ADD)

        val part = "Считается в портфеле «Основной». Из этой суммы в портфеле — ${Formats.money(1.25 * ETH_USD)}."
        assertTrue(shown().toString(), shown().contains(part))
        assertTrue("The wallet is worth what it was", shown().contains(Formats.money(1.75 * ETH_USD)))
        hidden = true
        assertTrue(shown().contains("Считается в портфеле «Основной». Из этой суммы в портфеле — ••••."))
        hidden = false

        tap(page(), ether)
        assertEquals(emptySet<String>(), wallet.left)
        assertTrue(shown().contains("Считается в портфеле «Основной»."))
    }

    /** The records hold ether: the same coins stay out of the wallet, others are added; «Отмена» adds nothing. */
    @Test fun coinsRecordedAlreadyAreAskedAbout() {
        metamask()
        host.portfolio.held = setOf("ethereum", "bitcoin")
        tap(page(), ADD)
        val ask = question()
        assertEquals("ETH: уже записаны в портфеле покупками. Это те же монеты?", UiDialogs.title(ask))
        assertEquals(
            listOf("Да, те же: не считать их ещё раз", "Нет, другие: добавить всё"),
            UiDialogs.items(ask),
        )
        press(UiDialogs.negative(ask))
        assertNull(wallet.place)

        tap(page(), ADD)
        choose(question(), 0)
        assertEquals(WalletPlace(null), wallet.place)
        assertEquals(setOf("ETHEREUM:", "ARBITRUM:"), wallet.left)

        repository.change { it.count("1", null) }
        val dialogs = ShadowDialog.getShownDialogs().size
        tap(page(), ADD)
        assertEquals("Left out already: nothing to ask", dialogs, ShadowDialog.getShownDialogs().size)
        assertEquals(WalletPlace(null), wallet.place)
    }

    @Test fun otherCoinsThanTheRecordedOnesAreAllAdded() {
        metamask()
        host.portfolio.held = setOf("ethereum")
        tap(page(), ADD)
        choose(question(), 1)
        assertEquals(WalletPlace(null), wallet.place)
        assertEquals(emptySet<String>(), wallet.left)
    }

    @Test fun aQuestionLeftOpenWhileAnotherAccountOpenedAddsNothing() {
        metamask()
        host.portfolio.held = setOf("ethereum")
        tap(page(), ADD)
        val ask = question()
        session.next()
        choose(ask, 1)
        assertNull(wallet.place)
        repository.change { it.count("1", WalletPlace(null)) }
        tap(page(), MOVE)
        val move = question()
        session.next()
        choose(move, 0)
        assertEquals(WalletPlace(null), wallet.place)
    }

    /** Counted in the open portfolio, the wallet is moved to another or counted in none. */
    @Test fun aWalletIsMovedToAnotherPortfolioOrCountedInNone() {
        metamask()
        repository.change { it.count("1", WalletPlace(null)) }
        tap(page(), MOVE)
        val ask = question()
        assertEquals("MetaMask: в каком портфеле считать", UiDialogs.title(ask))
        assertEquals(listOf("Трейдинг"), UiDialogs.items(ask))
        choose(ask, 0)
        assertEquals(WalletPlace("b1"), wallet.place)
        assertTrue(note(), note().endsWith(" · портфель «Трейдинг»"))
        val elsewhere = "Кошелёк считается в портфеле «Трейдинг», а в открытый сейчас «Основной» не входит."
        assertTrue(shown().toString(), shown().contains(elsewhere))

        tap(page(), "Считать в портфеле «Основной»")
        assertEquals(WalletPlace(null), wallet.place)
        tap(page(), STOP)
        assertNull(wallet.place)
        assertTrue(shown().contains(ADD))

        host.portfolio.books.remove("b1")
        repository.change { it.count("1", WalletPlace(null)) }
        assertNull("There is no other portfolio", button(page(), MOVE))
    }

    /** The row says which portfolio only when it is not the open one, the main or another. */
    @Test fun aWalletOfTheOpenPortfolioIsNotSaidToBeOfOne() {
        metamask()
        host.portfolio.id = "b1"
        repository.change { it.count("1", WalletPlace("b1")) }
        assertFalse(note(), note().contains("портфел"))
        repository.change { it.count("1", WalletPlace(null)) }
        assertTrue(note(), note().endsWith(" · портфель «Основной»"))
    }

    /** The portfolios are not loaded yet, or one was deleted on another device. */
    @Test fun aWalletOfAPortfolioUnknownHereSaysSo() {
        metamask()
        repository.change { it.count("1", WalletPlace("b7")) }
        assertTrue(note(), note().endsWith(" · другой портфель"))
        val another = "Кошелёк считается в другом портфеле, а в открытый сейчас «Основной» не входит."
        assertTrue(shown().toString(), shown().contains(another))
        tap(page(), STOP)
        assertNull(wallet.place)
    }

    private companion object {
        const val ADD = "Добавить в портфель «Основной»"
        const val MOVE = "Перенести в другой портфель"
        const val STOP = "Не считать в портфеле"
    }
}
