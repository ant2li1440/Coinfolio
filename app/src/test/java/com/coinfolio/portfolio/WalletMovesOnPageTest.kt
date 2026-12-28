package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.moves.MoveTeller
import com.coinfolio.portfolio.data.wallets.moves.WalletMove
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** «Последние операции» on the page of a connected wallet: what came to its addresses and what left them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletMovesOnPageTest : WalletsTestBase() {
    /** What the network tells of each address, and the addresses whose network does not answer. */
    private val told = mutableMapOf<String, List<WalletMove>>()
    private val silent = mutableSetOf<String>()
    private val questions = mutableListOf<String>()

    override val transfers = object : MoveTeller {
        override fun reads(address: FollowedAddress) = address.kind == AddressKind.BITCOIN

        override fun read(address: FollowedAddress): List<WalletMove> {
            questions += address.address
            if (address.address in silent) throw IOException("HTTP 503")
            return told[address.address].orEmpty()
        }
    }

    private fun move(id: String, quantity: String, minutes: Int) =
        WalletMove(Network.BITCOIN, id, AT + minutes * MINUTE, Network.BITCOIN.coin, BigDecimal(quantity))

    private fun day(minutes: Int): String = DateTimeFormatter.ofPattern("dd.MM.yyyy\u00A0HH:mm")
        .format(Instant.ofEpochMilli(AT + minutes * MINUTE).atZone(ZoneId.systemDefault()))

    /** The page's texts under «Последние операции», up to the next heading. */
    private fun moves(id: String = "1"): List<String> {
        val shown = shown(id)
        assertTrue(shown.toString(), HEADING in shown)
        return shown.subList(shown.indexOf(HEADING) + 1, shown.indexOf("АДРЕСА"))
    }

    /** The balances are read and shown, then the transfers. */
    private fun read() {
        page()
        answer()
        page()
        answer()
    }

    @Test fun whatCameAndWhatLeftTheNewestFirst() {
        follow(GENESIS, "", Wallet.LEDGER)
        told[GENESIS] = listOf(move("a", "0.25", 1), move("b", "-0.1", 2))
        assertFalse("Nothing was asked for yet", HEADING in shown())
        read()
        val shown = moves()
        assertEquals(
            listOf("Ушло", day(2), "−0,1 BTC", "Bitcoin", "Пришло", day(1), "+0,25 BTC", "Bitcoin"),
            shown,
        )
        val spoken = UiNodes.descriptions(page())
        assertTrue(spoken.toString(), "Ушло: −0,1 BTC, ${day(2)}, Bitcoin" in spoken)
        assertEquals("Asked for once", listOf(GENESIS), questions)
    }

    /** Only the last few are shown until all are asked for; on another wallet's page they still are. */
    @Test fun theRestIsShownWhenAskedFor() {
        follow(GENESIS, "", Wallet.LEDGER)
        told[GENESIS] = (1..7).map { move("t$it", "0.0$it", it) }
        read()
        val all = "Показать все"
        assertEquals(listOf(7, 6, 5, 4, 3).map { "+0,0$it BTC" }, moves().filter { "BTC" in it })
        redraws = 0
        tap(page(), all)
        assertEquals("The page is drawn again", 1, redraws)
        assertEquals(7, moves().count { "BTC" in it })
        assertFalse(all in shown())
    }

    /** Coins moved from one address of the wallet to another did not leave it: only the network's fee did. */
    @Test fun whatWentBetweenTheWalletsOwnAddressesDidNotLeaveIt() {
        follow(GENESIS, "", Wallet.LEDGER)
        follow(SEGWIT, "", Wallet.LEDGER)
        told[GENESIS] = listOf(move("a", "-0.5", 1), move("b", "0.2", 2))
        told[SEGWIT] = listOf(move("a", "0.499", 1), move("b", "-0.2", 2))
        read()
        assertEquals(listOf("Ушло", day(1), "−0,001 BTC", "Bitcoin"), moves())
    }

    /** What is worth less than a cent when it comes is sent to be noticed; what left is told however little it was. */
    @Test fun paymentsOfNextToNothingAreLeftOut() {
        follow(GENESIS, "", Wallet.LEDGER)
        told[GENESIS] = listOf(move("a", "0.0000001", 1), move("b", "-0.0000001", 2), move("c", "0.0000002", 3))
        read()
        val shown = moves()
        assertEquals(listOf("+0,0000002 BTC", "−0,0000001 BTC"), shown.filter { "BTC" in it })
        assertEquals(DUST, shown.last())
        assertFalse("Without anything left out nothing is said of it", run {
            told[GENESIS] = listOf(move("b", "-0.1", 2))
            tap(page(), REFRESH)
            read()
            DUST in shown()
        })
    }

    @Test fun hiddenAmountsAreHiddenHereToo() {
        follow(GENESIS, "", Wallet.LEDGER)
        told[GENESIS] = listOf(move("a", "0.25", 1))
        read()
        hidden = true
        assertEquals(listOf("Пришло", day(1), "${ExchangesScreen.PRIVATE_VALUE} BTC", "Bitcoin"), moves())
        val spoken = UiNodes.descriptions(page())
        assertFalse(spoken.toString(), spoken.any { "0,25" in it })
    }

    /** The wallet's other address is told all the same, and which one is not is said by its name. */
    @Test fun anAddressWhoseNetworkIsSilentIsNamed() {
        follow(GENESIS, "Старый", Wallet.LEDGER)
        follow(SEGWIT, "Новый", Wallet.LEDGER)
        told[SEGWIT] = listOf(move("a", "0.25", 1))
        silent += GENESIS
        read()
        val shown = moves()
        assertEquals("Сейчас не удалось прочитать операции: Старый.", shown.last())
        assertTrue(shown.toString(), "+0,25 BTC" in shown)
        assertFalse(shown.toString(), NONE in shown)

        silent.clear()
        tap(page(), REFRESH)
        read()
        assertEquals("Asked again with the balances", 4, questions.size)
        assertFalse(moves().any { "не удалось" in it })
    }

    /** Of an address that was never told of it is not known that nothing came. */
    @Test fun aWalletWhoseNetworkIsSilentSaysNothingElse() {
        follow(GENESIS, "Старый", Wallet.LEDGER)
        silent += GENESIS
        read()
        assertEquals(listOf("Сейчас не удалось прочитать операции: Старый."), moves())
    }

    @Test fun anAddressNobodyPaidSaysSo() {
        follow(GENESIS, "", Wallet.LEDGER)
        read()
        assertEquals(listOf(NONE), moves())
    }

    /** Where nobody tells transfers, what the balances showed is, and the page says so from the start. */
    @Test fun whereNobodyTellsThemTheBalancesDo() {
        follow(EVM, "", Wallet.LEDGER)
        read()
        val shown = moves()
        assertEquals(NONE, shown.first())
        assertTrue(shown.last(), shown.last().startsWith("Операции сетей, которые не сообщают их бесплатно"))
        assertEquals(emptyList<String>(), questions)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val SEGWIT = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val HEADING = "ПОСЛЕДНИЕ ОПЕРАЦИИ"
        const val REFRESH = "Обновить адреса"
        const val NONE = "Пока ничего не пришло и не ушло."
        const val DUST = "Поступления меньше цента не показаны: обычно это рассылки."
    }
}
