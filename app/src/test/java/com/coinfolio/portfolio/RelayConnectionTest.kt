package com.coinfolio.portfolio

import android.content.ClipboardManager
import android.os.Looper
import android.view.View
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.connect.RelaySide
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletServers
import com.coinfolio.portfolio.data.wallets.connect.WalletSide
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A wallet connected by WalletConnect in a build that has a project there: its page, the wallet's app opened once the
 * question is at the relay, the code for a wallet that no link opens, and a relay that does not answer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RelayConnectionTest : WalletsTestBase() {
    private val connection get() = screen.connection
    private val connector get() = AppContainer.of(activity).walletConnector
    private val side = RelaySide()
    private val relays = StandardTestDispatcher()

    @Before fun fakeRelay() = AppContainer.of(activity)
        .replaceWalletServers(relays, WalletServers(side.relay()) { error("no bridge") })

    /** The relay answers what was asked so far, and the screen hears it. */
    private fun relayAnswers() = repeat(TURNS) {
        relays.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The link the wallet's app [id] was opened with; null when none was. */
    private fun started(id: String): String? = shadowOf(activity).nextStartedActivity?.let {
        assertEquals(id, it.`package`)
        it.dataString
    }

    private fun buttons(page: View) = UiNodes.all(page, whole = true).map { it.description }

    @Test fun metaMaskIsConnectedByItsMainButton() {
        val root = connection(Wallet.METAMASK)
        val offered = listOf("Подключить MetaMask", "Показать QR-код", "Добавить адрес вручную")
        assertEquals(offered, buttons(root))
        val shown = texts(root)
        assertTrue(shown.contains("Нажмите «Подключить MetaMask»: откроется приложение кошелька."))
        assertTrue(shown.any { it.startsWith("Выберите в нём счета и подтвердите подключение.") })
        assertTrue(shown.any { it.startsWith("MetaMask передаёт адреса Ethereum и восьми совместимых сетей") })
        val waiting = "Ждём ответа MetaMask…"
        assertFalse(shown.contains(waiting))

        tap(root, "Подключить MetaMask")
        assertNull("Not before the question is there", started("io.metamask"))
        assertTrue(texts(connection(Wallet.METAMASK)).contains(waiting))
        connection.resumed()
        relayAnswers()
        val link = started("io.metamask")!!
        val uri = WalletSide.parameters(link).getValue("uri")
        side.agree(uri, mapOf("eip155" to listOf("eip155:1:$EVM"), "solana" to listOf("$SOLANA_CHAIN:$SOLANA")))
        relayAnswers()

        assertEquals(listOf(EVM, SOLANA), repository.state.value.addresses.map { it.address })
        assertEquals(listOf(AddressKind.EVM, AddressKind.SOLANA), repository.state.value.addresses.map { it.kind })
        assertEquals("One wallet", Wallet.METAMASK, repository.state.value.wallets.single().wallet)
        assertEquals(listOf("wallet/1"), host.opened)
        assertNull(connection.waiting)
    }

    /**
     * WalletConnect is asked for the addresses once. Nothing is signed there, and from then on the balances are read
     * without it, also when it lets this app in no more.
     */
    @Test fun theBalancesOfAConnectedWalletNeedNoRelay() {
        connection.open(WalletApp.METAMASK, null)
        relayAnswers()
        val uri = WalletSide.parameters(started("io.metamask")!!).getValue("uri")
        connection.resumed()
        side.agree(uri, mapOf("eip155" to listOf("eip155:1:$EVM")))
        relayAnswers()
        assertEquals(setOf("wc_proposeSession", "irn_subscribe", "irn_publish"), side.asked.map { it.first }.toSet())
        val said = side.heard(uri).mapNotNull { (_, message) -> message.optString("method").ifEmpty { null } }
        assertEquals("Told only that it is over", listOf("wc_sessionDelete"), said)
        assertTrue("The line is closed", side.lines.isEmpty())

        val lines = side.opened.size
        side.reachable = false
        AppContainer.of(activity).replaceWalletServers(relays, WalletServers(relay = null) { error("no bridge") })
        page()
        answer()
        assertEquals(listOf(EVM), read)
        assertTrue(shown().contains(Formats.money(1.75 * ETH_USD)))
        tap(page(), "Обновить адреса")
        answer()
        relayAnswers()
        assertEquals("Read again", listOf(EVM, EVM), read)
        assertEquals("The relay is not asked", lines, side.opened.size)
    }

    /** Rabby has no link that opens it with a question: its code comes first, with a link to paste on this phone. */
    @Test fun aWalletNoLinkOpensIsShownACode() {
        val root = connection(Wallet.RABBY)
        assertEquals(listOf("Показать QR-код", "Добавить адрес вручную"), buttons(root))
        assertTrue(texts(root).contains("Нажмите «Показать QR-код»: появится код для кошелька."))
        assertTrue(texts(root).any { it.startsWith("Отсканируйте его приложением Rabby.") })
        tap(root, "Показать QR-код")
        relayAnswers()
        val dialog = question()
        assertEquals("Подключить Rabby", UiDialogs.title(dialog))
        assertTrue(texts(dialog).any { it.startsWith("Rabby на этом же телефоне? Скопируйте ссылку") })
        tap(dialog.window!!.decorView, "Скопировать ссылку")
        val clip = activity.getSystemService(ClipboardManager::class.java).primaryClip!!
        val hidden = clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE")
        assertTrue("Not shown over the screen", hidden)
        assertTrue("The code stays", dialog.isShowing)
        assertNotNull(connection.waiting)
        assertNull("Nothing opens", shadowOf(activity).nextStartedActivity)
        side.agree(clip.getItemAt(0).text.toString(), mapOf("eip155" to listOf("eip155:1:$EVM")))
        relayAnswers()
        assertFalse(dialog.isShowing)
        assertEquals(EVM, repository.state.value.addresses.single().address)
    }

    /** One more address for a wallet no link opens is asked for by a code too. */
    @Test fun anAddressMoreIsAskedForByTheSameWay() {
        follow(EVM, "", Wallet.RABBY)
        tap(page(), "Добавить адрес")
        val how = question()
        assertEquals(listOf("Показать QR-код", "Добавить адрес вручную"), UiDialogs.items(how))
        choose(how, 0)
        assertEquals("Подключить Rabby", UiDialogs.title(question()))
        connection.stop()

        follow(EVM_TOO, "", Wallet.METAMASK)
        tap(page("2"), "Добавить адрес")
        assertEquals(listOf("Через приложение MetaMask", "Добавить адрес вручную"), UiDialogs.items(question()))
    }

    /** A BitBox holds bitcoin first of all, which its app does not tell this way: it is added by hand first. */
    @Test fun aBitBoxOffersTheAddressByHandFirst() {
        val root = connection(Wallet.BITBOX)
        assertEquals(listOf("Добавить адрес вручную", "Показать QR-код"), buttons(root))
        assertTrue(texts(root).contains("Откройте приложение BitBox и выберите нужный счёт."))
        assertEquals(listOf("Добавить адрес вручную"), buttons(connection(Wallet.KEYSTONE)))
    }

    @Test fun aRelayThatDoesNotAnswerIsSaid() {
        side.reachable = false
        connection.open(WalletApp.METAMASK, null)
        relayAnswers()
        val said = question()
        assertEquals("MetaMask", UiDialogs.title(said))
        assertTrue(UiDialogs.message(said)!!.startsWith("Сервер WalletConnect не ответил."))
        assertNull("The wallet is not opened in vain", shadowOf(activity).nextStartedActivity)
        assertNull(connector.pending)
        assertNull(connection.waiting)

        connection.showCode(WalletApp.RABBY, null)
        val code = question()
        relayAnswers()
        assertFalse("A code nobody can answer is closed", code.isShowing)
        assertTrue(UiDialogs.message(question())!!.startsWith("Сервер WalletConnect не ответил."))
    }

    @Test fun aWalletThatIsNotOnThePhoneIsWaitedForNoMore() {
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        connection.open(WalletApp.LEDGER, null)
        relayAnswers()
        val missing = question()
        assertEquals("Нет приложения Ledger", UiDialogs.title(missing))
        assertTrue(UiDialogs.message(missing)!!.endsWith("Если кошелёк на другом телефоне, покажите ему QR-код."))
        assertNull(connector.pending)
        assertNull(connection.waiting)
    }

    /** In front again before the relay took the question: nothing to wait for yet, and it is not asked twice. */
    @Test fun aQuestionOnItsWayIsLetArriveFirst() {
        side.slow = true
        connection.open(WalletApp.METAMASK, null)
        relayAnswers()
        connection.resumed()
        relayAnswers()
        assertEquals("The line it is asked by", 1, side.opened.size)
        assertNull(started("io.metamask"))
        side.slow = false
        relayAnswers()
        assertNotNull(started("io.metamask"))
        assertEquals("And the one its answer is waited for at", 2, side.opened.size)
        assertEquals(WalletApp.METAMASK, connection.waiting)
    }

    /** Stopped, or another account opened, while the question is on its way: the wallet is not opened after that. */
    @Test fun aQuestionOnItsWayIsStoppedToo() {
        connection.open(WalletApp.METAMASK, null)
        assertNotNull(connection.waiting)
        connection.stop()
        assertNull(connection.waiting)
        relayAnswers()
        connection.open(WalletApp.METAMASK, null)
        session.next()
        relayAnswers()
        assertNull(shadowOf(activity).nextStartedActivity)
        assertNull(connection.waiting)
    }

    @Test fun inEnglishAllOfItIsInEnglish() {
        AppLanguage.use(true)
        for (wallet in listOf(Wallet.METAMASK, Wallet.RABBY, Wallet.BITBOX)) {
            val root = connection(wallet)
            for (text in texts(root) + buttons(root)) assertTrue(text, text.none { it in 'а'..'я' })
        }
        connection.showCode(WalletApp.RABBY, null)
        for (text in texts(question())) assertTrue(text, text.none { it in 'а'..'я' })
    }

    private companion object {
        const val TURNS = 6
        const val EVM_TOO = "0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359"
        const val SOLANA_CHAIN = "solana:5eykt4UsFv8P8NJdTREpY1vzqKqZKvdp"
    }
}
