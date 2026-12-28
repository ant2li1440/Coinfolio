package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.WalletTransport
import java.io.IOException
import java.net.URLDecoder
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TON Connect: what the wallet is asked, what is read of its answers (sealed here by the protocol's own library as a
 * wallet does), and the bridge both sides leave their messages at.
 */
class TonConnectTest {
    private val keys = ConnectionKeys(ByteArray(32) { (3 + it * 7).toByte() })
    private val ton = TonConnect(keys)

    /** The keys of the wallet with the box [WALLET]. */
    private val wallet = ConnectionKeys(ByteArray(32) { (90 + it * 7).toByte() })

    /** [text] sealed for the app as the wallet does. */
    private fun sealed(text: String): String {
        val nonce = ByteArray(24) { it.toByte() }
        return Base64.getEncoder().encodeToString(nonce + NaclBox(wallet, keys.public).seal(text.toByteArray(), nonce))
    }

    private fun asked(link: String) = link.substringAfter('?').split('&').associate { pair ->
        pair.substringBefore('=') to URLDecoder.decode(pair.substringAfter('='), "UTF-8")
    }

    @Test fun theWalletIsAskedForTheAddressAlone() {
        val link = ton.request("https://app.tonkeeper.com/ton-connect", "https://example.com/m.json", "app.test://ton")
        assertTrue(link, link.startsWith("https://app.tonkeeper.com/ton-connect?v=2&id=$BOX&r="))
        val asked = asked(link)
        assertEquals("app.test://ton", asked["ret"])
        val request = JSONObject(asked.getValue("r"))
        assertEquals("https://example.com/m.json", request.getString("manifestUrl"))
        assertEquals("[{\"name\":\"ton_addr\"}]", request.getJSONArray("items").toString())
        assertFalse("No proof: it would be a signature", link.contains("proof"))

        val shown = ton.request("https://wallet.test/open?deeplink=ton", "https://example.com/m.json", null)
        assertTrue(shown, shown.startsWith("https://wallet.test/open?deeplink=ton&v=2&id="))
        assertEquals("On another phone it opens nothing", "none", asked(shown)["ret"])
    }

    @Test fun theAddressIsReadFromTheWalletsAnswer() {
        assertEquals(WalletAnswer.Shown(listOf("0:" + "ab".repeat(32))), ton.answer(WALLET, CONNECTED))
        assertEquals("Its box in capitals", ton.answer(WALLET, CONNECTED), ton.answer(WALLET.uppercase(), CONNECTED))
    }

    @Test fun theAddressIsTakenFromItsOwnItem() {
        val proof = """{"name":"ton_proof","address":"0:00","network":"-239"}"""
        val address = """{"name":"ton_addr","address":"0:11","network":"-239"}"""
        fun told(vararg items: String) =
            ton.answer(WALLET, sealed("""{"event":"connect","payload":{"items":[${items.joinToString()}]}}"""))
        assertEquals(WalletAnswer.Shown(listOf("0:11")), told(proof, address))
        assertEquals(WalletAnswer.Failed("the wallet answered without an address"), told(proof))
    }

    @Test fun aRefusalIsToldFromAFailure() {
        assertEquals(WalletAnswer.Refused, ton.answer(WALLET, REFUSED))
        assertEquals(WalletAnswer.Failed("the wallet answered 2"), ton.answer(WALLET, BROKEN))
        assertTrue(ton.answer(WALLET, NO_ADDRESS) is WalletAnswer.Failed)
        assertEquals(WalletAnswer.Failed("an address of a test network"), ton.answer(WALLET, TEST_NETWORK))
    }

    /** Whoever knows the box can leave a message in it: one that is no answer of a wallet is passed over. */
    @Test fun aMessageThatIsNoAnswerIsPassedOver() {
        assertNull("Something else a wallet says", ton.answer(WALLET, OTHER))
        assertNull("Sealed by another", ton.answer(BOX, CONNECTED))
        assertNull("From no box", ton.answer("box", CONNECTED))
        assertNull(ton.answer("zz".repeat(32), CONNECTED))
        assertNull("From a key of zeros", ton.answer("00".repeat(32), CONNECTED))
        for (text in listOf("", "AA==", "not base64!", CONNECTED.take(40))) assertNull(text, ton.answer(WALLET, text))
    }

    @Test fun theWalletIsToldThatTheConnectionIsOver() {
        val told = Base64.getDecoder().decode(ton.goodbye(WALLET))
        val text = NaclBox(wallet, keys.public).open(told.copyOfRange(24, told.size), told.copyOf(24))!!
        val said = JSONObject(String(text))
        assertEquals("disconnect", said.getString("method"))
        assertEquals("[]", said.getJSONArray("params").toString())
        assertNull(ton.goodbye("no box"))
    }

    private val sent = mutableListOf<Pair<String, String>>()

    private fun bridge(stream: String) = TonBridge(
        "https://bridge.test/bridge",
        object : WalletTransport {
            override fun get(url: String) = error("not asked")
            override fun post(url: String, json: String) = "{}".also { sent += url to json }
        },
    ) { address ->
        assertEquals("https://bridge.test/bridge/events?client_id=$BOX", address)
        stream.reader().buffered()
    }

    private fun event(from: String, message: String) =
        "event: message\r\nid: 7\r\ndata: {\"from\":\"$from\",\"message\":\"$message\"}\r\n\r\n"

    @Test fun theBridgeIsListenedToUntilTheWalletAnswers() {
        val stream = "retry: 3000\n\nevent: heartbeat\ndata: heartbeat\n\n" + event(WALLET, OTHER) +
            event("nobody", "") + event(WALLET, CONNECTED) + event(WALLET, REFUSED)
        val answered = bridge(stream).answer(ton.box, { true }, ton::answer)
        assertEquals(WALLET, answered.from)
        assertEquals(WalletAnswer.Shown(listOf("0:" + "ab".repeat(32))), answered.answer)
    }

    @Test fun aStreamThatEndsWithoutAnAnswerIsAFailureToAsk() {
        assertThrows(IOException::class.java) { bridge(event(WALLET, OTHER)).answer(ton.box, { true }, ton::answer) }
    }

    /** The bridge says something every few seconds: that is when it is seen that nobody waits any more. */
    @Test fun aStreamNobodyWaitsForIsReadNoFurther() {
        val stream = "event: heartbeat\n".repeat(5) + event(WALLET, CONNECTED)
        var asked = 0
        assertThrows(IOException::class.java) { bridge(stream).answer(ton.box, { ++asked < 3 }, ton::answer) }
        assertEquals(3, asked)
    }

    /** A bridge cannot fill the phone's memory with a line that never ends. */
    @Test fun aBridgeThatSaysTooMuchIsAFailure() {
        val stream = ByteArray(20) { 'x'.code.toByte() }
        assertEquals(20, Capped(stream.inputStream(), 20).readBytes().size)
        assertThrows(IOException::class.java) { Capped(stream.inputStream(), 19).bufferedReader().readLine() }
        val single = Capped(stream.inputStream(), 1)
        single.read()
        assertThrows(IOException::class.java) { single.read() }
    }

    @Test fun aMessageIsLeftForTheOtherBox() {
        bridge("").send(ton.box, WALLET, "c2VhbGVk")
        assertEquals(listOf("https://bridge.test/bridge/message?client_id=$BOX&to=$WALLET&ttl=300" to "c2VhbGVk"), sent)
    }

    private companion object {
        const val BOX = "bb50ff9e82a574cfbf820e97f60fb9c143ec7415cf514f8cfd98eff59e059614"
        const val WALLET = "b709001cacee90feada1ae3d7f491db6e06dc0f02c37cf76319a6dfdcfa6bc0f"
        const val CONNECTED =
            "ERgfJi00O0JJUFdeZWxzeoGIj5adpKuyC/NZXVKDTTXiRih1U95aS5IM2itDZrcB1z1crnCKBbsofozPbnmqKyGLVjjG6gYS" +
            "UOc4zOeX2jAAFkAae/KcHHR48dzBiqro+jdcfxt+9tCGJF+KL9+Sy8R5YoXxJ5i3ImEsW/Ejee7inIE4q+lv8S2eCIWAHYpE" +
            "wtIBTN1Gjoi30AXMM2Oj+fgS5AD9pOcaEH2r69dFp8GHMHaBLZQnhUAGmEwO+14b1ZqR4ER8pb+DWA/nLwLsBv/iPCLOW2cU" +
            "nai3csD4WkpPY+ckoJaiBALfUOsdSXfqygyT58UwbBHXCsXWI1p/yRCdjTmPJUrlqJKjh8siD8tspmtBzE27MoWv3lw8Jqgr" +
            "7p1RQOb3SOS/LfA="
        const val TEST_NETWORK =
            "ERgfJi00O0JJUFdeZWxzeoGIj5adpKuy1YgaoZsv6deY6kt6z0x5V5IM2itDZrcB1z1crnCKBbsofozPbnmqKyGLVjjG6gYS" +
            "UOc4zOeX2jAAFkAae/KcHHR48dzBiqro+jdcfxt+9tCGJF+KL9+Sy8R5YoXxJ5i3ImEsW/Ejee7inIE4q+lv8S2eCIWAHYpE" +
            "wtIBTN1Gjoi30AXMM2Oj+fgS5AD9pOcaEH2r69dFp8GHMHaBLZQnhUAGmEwO+14b1ZqR4EVtsL/fDx3+JA3OAM2lfyLESXUI" +
            "nfP0ac3xQnxPUecgnZ2CHkmRUKVaCzChtV3sr4IiYATbS5qPO1Ex2Aiali2NdR3l896mm8A5BIAkpiYT3XOqEYHggVxSa5Iv" +
            "5ZNEQOSwR7u/"
        const val NO_ADDRESS =
            "ERgfJi00O0JJUFdeZWxzeoGIj5adpKuyNJIVQP3tQWhPftGk2+P6WJIM2itDZrcB1z1crnCKBbsofozPbnmqKyGLVjjG6gYS" +
            "UOc4zOeX2jAAFkAae/K6Ejh9+c+K0+2+ryJ+YwI="
        const val REFUSED =
            "ERgfJi00O0JJUFdeZWxzeoGIj5adpKuyIw/IsOWRv0dm9zvgxBWQE5IM2itDZrcB1z1crnCKBbsoA8WfdXL6MzyFHSyFqVtR" +
            "E/N7j/Da0iBHQUgaIsaDWzgjr4nTnKrx8Cpwfxh/psiIU02LOY2T3dQ3McmkeduoPg=="
        const val BROKEN =
            "ERgfJi00O0JJUFdeZWxzeoGIj5adpKuywQeHB4EoySPYUZXQtN4YPZIM2itDZrcB1z1crnCKBbsoA8WfdXL6MzyFHSyFqVtR" +
            "E/N7j/Da0iBHQUgaIsaDWzgjrpXB3e3v5jhke10gpr/LaFeILt6Dmsom"
        const val OTHER = "ERgfJi00O0JJUFdeZWxzeoGIj5adpKuy1FddXikZvd1lUekfZxMV2JIMzThVfa9XzyUduTzIQrE4fprPMz/1"
    }
}
