package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.BufferedReader
import java.io.IOException
import java.io.StringReader
import java.util.Base64
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One connection to a wallet's app at a time: what the link asks, the answer that comes back with a link or over a
 * bridge that may fail meanwhile, a connection kept while this app is closed, and one that is over.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletConnectorTest {
    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private val store = Memory()
    private var now = 1_000_000L

    /** What each listening to the bridge gives in turn, and the messages left there. */
    private val streams = ArrayDeque<() -> String>()
    private var endless: BufferedReader? = null
    private val listened = mutableListOf<String>()
    private val left = mutableListOf<Pair<String, String>>()
    private var leaves = true

    /** The connector as another start of the app makes it, on the same [store]. */
    private fun TestScope.connector() = WalletConnector(
        store,
        WalletSide.CARD,
        StandardTestDispatcher(testScheduler),
        { now + currentTime },
        WalletServers(relay = null, ::bridge),
    )

    private fun bridge(url: String): TonBridge {
        val transport = object : WalletTransport {
            override fun get(url: String) = error("not asked")
            override fun post(url: String, json: String): String {
                if (!leaves) throw IOException("no network")
                left += url to json
                return "{}"
            }
        }
        return TonBridge(url, transport) { address ->
            listened += address
            endless ?: (streams.removeFirstOrNull() ?: { "" })().reader().buffered()
        }
    }

    private fun parameters(link: String) = WalletSide.parameters(link)
    private fun phantom(asked: String, address: String) = WalletSide.phantom(asked, address)
    private fun ton(asked: String) = WalletSide.ton(asked, TON)

    @Test fun phantomAnswersWithTheLinkBack() = runTest {
        val connector = connector()
        val asked = connector.begin(WalletApp.PHANTOM, null)
        assertEquals("coinfolio://wallet/phantom", parameters(asked)["redirect_link"])
        assertEquals("https://app.test/", parameters(asked)["app_url"])
        val back = phantom(asked, SOLANA)
        assertNull("Another link", connector.answered("https://x.test/", back::get))
        assertNull("Of another wallet", connector.answered("coinfolio://wallet/tonkeeper", back::get))

        val connected = connector.answered("coinfolio://wallet/phantom?data=1", back::get)!!
        assertEquals(WalletApp.PHANTOM, connected.app)
        assertNull("A new wallet", connected.owner)
        assertEquals(WalletAnswer.Shown(listOf(SOLANA)), connected.answer)
        assertNull("The connection is over", connector.pending)
        assertNull("The same link again brings nothing", connector.answered("coinfolio://wallet/phantom", back::get))
        assertEquals("Its key is kept no more", "", store.text)
    }

    @Test fun trezorSuiteAnswersWithTheLinkBack() = runTest {
        val connector = connector()
        val asked = parameters(connector.begin(WalletApp.TREZOR, "3"))
        assertEquals("The app", asked["appName"])
        val callback = asked.getValue("callback")
        assertTrue(callback, callback.startsWith("coinfolio://wallet/trezor?id="))
        val back = mapOf("id" to parameters(callback)["id"], "response" to TrezorSide.agreed())
        val forged = back + ("id" to "1")
        assertNull("Not its answer", connector.answered("coinfolio://wallet/trezor", forged::get))
        assertNotNull("The answer is waited for still", connector.pending)

        val connected = connector.answered("coinfolio://wallet/trezor?id=1", back::get)!!
        assertEquals("3", connected.owner)
        assertEquals(TrezorSide.FOLLOWED, (connected.answer as WalletAnswer.Shown).addresses)
        assertNull(connector.pending)
    }

    /** The phone may close this app while the wallet's is open. */
    @Test fun aConnectionOutlivesTheAppBeingClosed() = runTest {
        val asked = connector().begin(WalletApp.PHANTOM, "4")
        val connected = connector().answered("coinfolio://wallet/phantom", phantom(asked, SOLANA)::get)!!
        assertEquals("4", connected.owner)
        assertEquals(WalletAnswer.Shown(listOf(SOLANA)), connected.answer)
    }

    @Test fun aRefusalEndsTheConnectionToo() = runTest {
        val connector = connector()
        connector.begin(WalletApp.PHANTOM, null)
        val connected = connector.answered("coinfolio://wallet/phantom", mapOf("errorCode" to "4001")::get)!!
        assertEquals(WalletAnswer.Refused, connected.answer)
        assertNull(connector.pending)
    }

    /** An answer to a connection of before, sealed for its key, says nothing to the one begun after it. */
    @Test fun anotherConnectionTakesThePlaceOfTheOneBefore() = runTest {
        val connector = connector()
        val first = connector.begin(WalletApp.PHANTOM, null)
        val second = connector.begin(WalletApp.PHANTOM, "2")
        assertNotEquals(first, second)
        val late = connector.answered("coinfolio://wallet/phantom", phantom(first, SOLANA)::get)!!
        assertTrue(late.answer.toString(), late.answer is WalletAnswer.Failed)
    }

    @Test fun aConnectionIsOverWithItsTimeOrWhenItIsCancelled() = runTest {
        val connector = connector()
        val asked = connector.begin(WalletApp.PHANTOM, null)
        now += WalletConnector.KEPT_MILLIS
        assertNotNull(connector.pending)
        now += 1
        assertNull(connector.pending)
        assertNull(connector.answered("coinfolio://wallet/phantom", phantom(asked, SOLANA)::get))

        connector.begin(WalletApp.TONKEEPER, null)
        connector.cancel()
        assertNull(connector.pending)
        assertNull(connector.listen())
        now -= 1_000
        connector.begin(WalletApp.PHANTOM, null)
        now -= 1
        assertNull("The clock was set back", connector.pending)
    }

    @Test fun aTonWalletAnswersAtItsBridge() = runTest {
        val connector = connector()
        val asked = connector.begin(WalletApp.TONKEEPER, "7")
        assertTrue(asked, asked.startsWith("https://app.tonkeeper.com/ton-connect?v=2&id="))
        assertEquals("coinfolio://wallet/tonkeeper", parameters(asked)["ret"])
        val manifest = JSONObject(parameters(asked).getValue("r")).getString("manifestUrl")
        assertEquals("https://app.test/m.json", manifest)
        assertNull("Its link back brings no answer", connector.answered("coinfolio://wallet/tonkeeper") { null })
        streams += { ton(asked) }

        val connected = connector.listen()!!
        assertEquals("7", connected.owner)
        assertEquals(WalletAnswer.Shown(listOf(TON)), connected.answer)
        assertNull(connector.pending)
        val box = parameters(asked)["id"]
        assertEquals(listOf("https://bridge.tonapi.io/bridge/events?client_id=$box"), listened)
        assertTrue("The wallet is told it is over", left.single().first.contains("message?client_id=$box&to="))

        val shown = connector.begin(WalletApp.SAFEPAL, null, elsewhere = true)
        assertEquals("On another phone it opens nothing", "none", parameters(shown)["ret"])
    }

    /** The bridge ends the stream or cannot be reached: it is listened to again, less and less often. */
    @Test fun aBridgeThatFailsIsListenedToAgain() = runTest {
        val connector = connector()
        val asked = connector.begin(WalletApp.TONKEEPER, null)
        repeat(3) { streams += { throw IOException("no network") } }
        streams += { "event: heartbeat\n\n" }
        streams += { ton(asked) }
        leaves = false
        val connected = connector.listen()!!
        assertEquals("It is no matter that the wallet was not told", WalletAnswer.Shown(listOf(TON)), connected.answer)
        assertEquals(5, listened.size)
        assertEquals(1_000L + 2_000 + 4_000 + 8_000, currentTime)
    }

    @Test fun anAnswerToAConnectionJustCancelledIsNotTaken() = runTest {
        val connector = connector()
        val asked = connector.begin(WalletApp.TONKEEPER, null)
        streams += {
            // Cancelled between the answer being read and being taken.
            launch { connector.cancel() }
            ton(asked)
        }
        assertNull(connector.listen())
    }

    /** The bridge says every few seconds that it is there: that is not read on once nobody waits. */
    @Test fun aBridgeIsReadNoFurtherOnceTheConnectionIsCancelled() = runTest {
        val connector = connector()
        connector.begin(WalletApp.TONKEEPER, null)
        var read = 0
        endless = object : BufferedReader(StringReader("")) {
            override fun readLine(): String? {
                if (++read == 3) connector.cancel()
                return "event: heartbeat".takeIf { read < 100 }
            }
        }
        assertNull(connector.listen())
        assertEquals(3, read)
    }

    @Test fun aWalletWhoseOwnerSaidNoIsToldNothing() = runTest {
        val connector = connector()
        val asked = connector.begin(WalletApp.TONKEEPER, null)
        streams += { WalletSide.tonRefusal(asked) }
        assertEquals(WalletAnswer.Refused, connector.listen()!!.answer)
        assertNull(connector.pending)
        assertTrue("There is no connection to end", left.isEmpty())
    }

    @Test fun listeningEndsWithTheConnection() = runTest {
        val connector = connector()
        connector.begin(WalletApp.TONKEEPER, null)
        assertNull("Nobody answered in time", connector.listen())
        val latest = WalletConnector.KEPT_MILLIS + 15_000
        assertTrue(currentTime.toString(), currentTime in WalletConnector.KEPT_MILLIS..latest)

        val asked = connector.begin(WalletApp.TONKEEPER, null)
        listened.clear()
        streams += {
            // Cancelled while the bridge is listened to: what comes after is not read.
            connector.cancel()
            ton(asked)
        }
        assertNull(connector.listen())
        assertEquals(1, listened.size)
        assertTrue("Nobody is told anything", left.isEmpty())
    }

    @Test fun anotherConnectionEndsTheListeningToTheOneBefore() = runTest {
        val connector = connector()
        val first = connector.begin(WalletApp.TONKEEPER, null)
        val listening = async { connector.listen() }
        streams += {
            connector.begin(WalletApp.PHANTOM, null)
            ton(first)
        }
        assertNull(listening.await())
        assertEquals("The one begun after goes on", WalletApp.PHANTOM, connector.pending?.app)
        assertNull("It is not answered at a bridge", connector.listen())
        assertEquals(1, listened.size)
    }

    @Test fun aKeptConnectionThatCannotBeReadIsNone() = runTest {
        val connector = connector()
        val good = PendingConnection(WalletApp.PHANTOM, ConnectionKeys.fresh(), null, now).text()
        store.text = good
        assertEquals(WalletApp.PHANTOM, connector.pending?.app)
        val key = Base64.getEncoder().encodeToString(ByteArray(3))
        val spoilt = listOf(
            "", "{", "{}", good.replace("PHANTOM", "NONE"),
            JSONObject(good).put("secret", "???").toString(),
            JSONObject(good).put("secret", key).toString(),
        )
        for (text in spoilt) {
            store.text = text
            assertNull(text, connector.pending)
        }
        store.text = null
        assertNull(connector.pending)
    }

    @Test fun onlyTheWalletsWithAnAppToAskHaveOne() {
        assertEquals(WalletApp.TONKEEPER, WalletApp.of(Wallet.TONKEEPER))
        assertNull(WalletApp.of(Wallet.EXODUS))
        assertNull(WalletApp.of(Wallet.KEYSTONE))
        assertEquals(WalletApp.entries.size, WalletApp.entries.map { it.wallet }.toSet().size)
        for (app in WalletApp.entries) {
            val ton = app.protocol as? Protocol.Ton ?: continue
            assertFalse(ton.link, ton.link.endsWith("/"))
            assertTrue(ton.bridge, ton.bridge.startsWith("https://"))
        }
    }

    private companion object {
        const val SOLANA = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
        val TON = "0:" + "ab".repeat(32)
    }
}
