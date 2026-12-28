package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import java.net.URLDecoder
import java.util.Base64
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One connection to a wallet by WalletConnect: the question left at the relay, the answer that comes there in two
 * parts, a line that breaks and an app closed between them, and a wallet's owner who says no.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelayConnectorTest {
    private val store = object : WalletBook.Store {
        var text: String? = null
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }
    private val side = RelaySide()
    private val shown = mapOf("eip155" to listOf("eip155:1:$EVM", "eip155:56:$EVM"))

    /** The connector as another start of the app makes it, on the same [store]; a build may have no [relay]. */
    private fun TestScope.connector(relay: WalletRelay? = side.relay()) = WalletConnector(
        store,
        WalletSide.CARD,
        StandardTestDispatcher(testScheduler),
        { NOW + currentTime },
        WalletServers(relay) { error("no bridge") },
    )

    /** The question the link [asked] of a wallet carries after [link]. */
    private fun uri(asked: String, link: String): String {
        assertTrue(asked, asked.startsWith(link))
        return URLDecoder.decode(asked.removePrefix(link), "UTF-8").also { assertTrue(it, it.startsWith("wc:")) }
    }

    /** Asks a wallet with [connector] and leaves the question at the relay: what the wallet's code carries. */
    private suspend fun left(connector: WalletConnector): String =
        connector.begin(WalletApp.RABBY, "7").also { assertTrue(connector.announce()) }

    @Test fun aWalletAnswersAtTheRelay() = runTest {
        val connector = connector()
        val uri = uri(connector.begin(WalletApp.METAMASK, "7"), "metamask://wc?uri=")
        assertTrue(connector.announce())
        assertTrue("The line is not kept open under the wallet", side.lines.isEmpty())
        val about = side.question(uri).getJSONObject("params").getJSONObject("proposer").getJSONObject("metadata")
        assertEquals("coinfolio://wallet/metamask", about.getJSONObject("redirect").getString("native"))
        assertNull("Its link back brings no answer", connector.answered("coinfolio://wallet/metamask") { null })
        side.agree(uri, shown)

        val connected = connector.listen()!!
        assertEquals(WalletApp.METAMASK, connected.app)
        assertEquals("7", connected.owner)
        assertEquals(WalletAnswer.Shown(listOf(EVM)), connected.answer)
        assertNull(connector.pending)
        assertTrue(side.lines.isEmpty())
    }

    /** The security of it: the wallet is told that its addresses came and that it is over, and nothing else. */
    @Test fun nothingIsAskedOfTheWalletAfterwards() = runTest {
        val connector = connector()
        val uri = left(connector)
        side.agree(uri, shown)
        assertNotNull(connector.listen())
        val (thanks, goodbye) = side.heard(uri)
        assertEquals(1103 to RelaySide.SETTLED, thanks.first to thanks.second.getLong("id"))
        assertEquals(1112 to "wc_sessionDelete", goodbye.first to goodbye.second.getString("method"))
        val asked = side.asked.map { it.first }
        assertEquals(listOf("wc_proposeSession", "irn_subscribe", "irn_subscribe", "irn_publish", "irn_publish"), asked)
        assertEquals("One name in one connection", 1, side.opened.map(::name).toSet().size)
        connector.begin(WalletApp.RABBY, null)
        connector.announce()
        assertEquals("Another in the next one", 2, side.opened.map(::name).toSet().size)
    }

    /** Who opened a line to the relay at [url]. */
    private fun name(url: String): String {
        val said = WalletSide.parameters(url).getValue("auth").split('.')[1]
        return JSONObject(String(Base64.getUrlDecoder().decode(said))).getString("iss")
    }

    @Test fun eachWalletIsOpenedByItsOwnLink() = runTest {
        val connector = connector()
        val links = WalletApp.entries.filter { it.protocol is Protocol.WalletConnect }.associateWith { app ->
            uri(connector.begin(app, null, elsewhere = true), "")
            connector.begin(app, null).substringBefore("wc%3A")
        }
        assertEquals("ledgerlive://wc?uri=", links[WalletApp.LEDGER])
        assertEquals("tangem://wc?uri=", links[WalletApp.TANGEM])
        assertEquals("https://link.trustwallet.com/wc?uri=", links[WalletApp.TRUST])
        assertTrue("Taken from a code or pasted", links.getValue(WalletApp.BITBOX).startsWith("wc:"))
        assertEquals(setOf(WalletApp.BITBOX, WalletApp.RABBY), WalletApp.entries.filterNot { it.opens }.toSet())
    }

    /** The phone closed this app between the two parts: the wallet's key is kept, the relay hands it over once. */
    @Test fun anAnswerInTwoPartsOutlivesTheAppBeingClosed() = runTest {
        val before = connector()
        val uri = left(before)
        side.accept(uri)
        val listening = async { before.listen() }
        runCurrent()
        listening.cancel()
        runCurrent()
        side.settle(uri, shown)
        val connected = connector().listen()!!
        assertEquals("7", connected.owner)
        assertEquals(WalletAnswer.Shown(listOf(EVM)), connected.answer)
    }

    /** The first wallet whose owner agrees is the only one listened to, also when the app was closed meanwhile. */
    @Test fun anotherAnswerToTheSameCodeIsNotTaken() = runTest {
        val before = connector()
        val uri = left(before)
        side.accept(uri)
        val listening = async { before.listen() }
        runCurrent()
        side.intrude(uri)
        side.refuse(uri, code = 5000)
        runCurrent()
        assertTrue("Waited for still", listening.isActive)
        listening.cancel()
        runCurrent()
        side.intrude(uri)
        side.settle(uri, shown)
        assertEquals(WalletAnswer.Shown(listOf(EVM)), connector().listen()!!.answer)
    }

    /** Given up between the two parts of the answer: the wallet does not keep a connection nobody uses. */
    @Test fun aWalletIsToldWhenNobodyWaitsAnyMore() = runTest {
        val connector = connector()
        val uri = left(connector)
        side.accept(uri)
        val listening = async { connector.listen() }
        runCurrent()
        connector.cancel()
        listening.cancel()
        runCurrent()
        assertEquals(listOf(1112 to "wc_sessionDelete"), side.heard(uri).map { it.first to it.second["method"] })
        assertTrue(side.lines.isEmpty())
        side.settle(uri, shown)
        assertNull(connector().listen())
    }

    /** A screen that is only made again goes on waiting: the wallet hears no goodbye. */
    @Test fun aWalletStillWaitedForHearsNothing() = runTest {
        val connector = connector()
        val uri = left(connector)
        side.accept(uri)
        val listening = async { connector.listen() }
        runCurrent()
        listening.cancel()
        runCurrent()
        assertEquals(emptyList<Any>(), side.heard(uri))
    }

    @Test fun aLineThatBreaksIsOpenedAgain() = runTest {
        val connector = connector()
        val uri = left(connector)
        val listening = async { connector.listen() }
        runCurrent()
        side.accept(uri)
        runCurrent()
        side.lines.single().breaks()
        side.settle(uri, shown)
        assertEquals(WalletAnswer.Shown(listOf(EVM)), listening.await()!!.answer)
        assertEquals("The question, and two lines after it", 3, side.opened.size)
        assertEquals(1_000L, currentTime)
    }

    @Test fun anOwnerWhoSaysNoEndsItToo() = runTest {
        val connector = connector()
        val uri = left(connector)
        side.refuse(uri, code = 5000)
        assertEquals(WalletAnswer.Refused, connector.listen()!!.answer)
        assertNull(connector.pending)
        assertTrue("There is nobody to say goodbye to", side.asked.none { it.first == "irn_publish" })
    }

    @Test fun aRelayThatCannotBeReachedIsTold() = runTest {
        val connector = connector()
        connector.begin(WalletApp.METAMASK, null)
        side.reachable = false
        assertFalse(connector.announce())
        side.reachable = true
        side.refusal = JSONObject().put("code", 3000)
        assertFalse("The project is not known there", connector.announce())
        connector.begin(WalletApp.PHANTOM, null)
        assertTrue("Its link carries the question", connector.announce())
        connector.cancel()
        assertTrue(connector.announce())
    }

    @Test fun listeningEndsWithTheConnection() = runTest {
        val connector = connector()
        left(connector)
        assertNull("Nobody answered in time", connector.listen())
        val latest = WalletConnector.KEPT_MILLIS + 75_000
        assertTrue(currentTime.toString(), currentTime in WalletConnector.KEPT_MILLIS..latest)
        assertTrue(side.lines.isEmpty())

        val uri = left(connector)
        val listening = async { connector.listen() }
        runCurrent()
        connector.cancel()
        side.accept(uri)
        runCurrent()
        assertNull("What comes after it is not kept", connector.pending)
        assertEquals("", store.text)
        listening.cancel()
    }

    /** A build without a project at WalletConnect connects these wallets by their addresses, as before. */
    @Test fun withoutARelayItsWalletsHaveNoAppToAsk() = runTest {
        val without = connector(relay = null)
        assertNull(without.app(Wallet.METAMASK))
        assertEquals(WalletApp.TONKEEPER, without.app(Wallet.TONKEEPER))
        assertNull(without.app(Wallet.EXODUS))
        assertEquals(WalletApp.METAMASK, connector().app(Wallet.METAMASK))
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val EVM = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"
    }
}
