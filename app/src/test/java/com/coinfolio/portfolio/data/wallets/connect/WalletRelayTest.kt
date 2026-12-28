package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Base58
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What is said to WalletConnect's relay, and what is made of what it says. */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletRelayTest {
    private val side = RelaySide()
    private val relay = side.relay()
    private val name = ByteArray(32) { 9 }

    private suspend fun fails(why: String, talk: suspend RelayTalk.() -> Unit) {
        try {
            relay.connected(name, talk)
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains(why))
            return
        }
        fail("Nothing failed")
    }

    @Test fun theRelayIsToldWhoAsks() = runTest {
        repeat(2) { relay.connected(name) { } }
        assertTrue("The lines are closed after it", side.lines.isEmpty())
        val url = side.opened.first()
        assertTrue(url, url.startsWith("wss://relay.test/?auth="))
        val asked = WalletSide.parameters(url)
        assertEquals("p".repeat(32), asked["projectId"])
        assertEquals("app.test", asked["packageName"])
        val (head, said, signature) = asked.getValue("auth").split('.')
        assertEquals("""{"alg":"EdDSA","typ":"JWT"}""", String(Base64.getUrlDecoder().decode(head)))
        val claims = JSONObject(String(Base64.getUrlDecoder().decode(said)))
        assertEquals("wss://relay.test", claims.getString("aud"))
        assertEquals(1_700_000_000L, claims.getLong("iat"))
        assertEquals(1_700_086_400L, claims.getLong("exp"))
        assertEquals(64, claims.getString("sub").length)

        val key = Base58.decode(claims.getString("iss").removePrefix("did:key:z"))!!
        assertEquals("An Ed25519 key", listOf(0xED.toByte(), 1.toByte()), key.take(2))
        val checked = Ed25519Signer().apply {
            init(false, Ed25519PublicKeyParameters(key, 2))
            "$head.$said".toByteArray().let { update(it, 0, it.size) }
        }
        assertTrue("Signed by that key", checked.verifySignature(Base64.getUrlDecoder().decode(signature)))
        assertTrue("Another word each time", side.opened[0] != side.opened[1])
    }

    @Test fun aMessageIsHandedOverAndAcknowledged() = runTest {
        side.leave("t", "early")
        side.leave("other", "not ours")
        relay.connected(name) {
            subscribe("t")
            assertEquals("early", message().text)
            side.leave("t", "late")
            publish("t", "ours", tag = 7, seconds = 300)
            val late = message()
            assertEquals("One that came while the relay was asked is kept", "t" to "late", late.topic to late.text)
            assertEquals(2, side.lines.single().acknowledged.size)
        }
        val (method, left) = side.asked.last()
        assertEquals("irn_publish", method)
        val said = """{"topic":"t","message":"ours","ttl":300,"tag":7,"prompt":false}"""
        assertTrue(left.toString(), JSONObject(said).similar(left))
    }

    @Test fun aRefusalOfTheRelayIsAFailure() = runTest {
        side.refusal = JSONObject().put("code", -32000)
        fails("-32000") { subscribe("t") }
        side.reachable = false
        fails("no network") { }
        assertTrue(side.lines.isEmpty())
    }

    @Test fun whatTheRelaySaysWrongIsAFailure() = runTest {
        fails("unexpected") {
            side.lines.single().say("hello")
            subscribe("t")
        }
        fails("unexpected") {
            side.lines.single().say("""{"id":1,"method":"irn_subscription","params":{}}""")
            message()
        }
        fails("broken") {
            side.lines.single().breaks()
            message()
        }
    }

    @Test fun aRelayThatHandsOverTooMuchIsAFailure() = runTest {
        repeat(65) { side.leave("t", "$it") }
        fails("too much") {
            subscribe("t")
            publish("t", "ours", tag = 7, seconds = 300)
        }
    }

    /** A line that went dead says nothing: neither a question nor a message is waited for forever. */
    @Test fun silenceIsAFailure() = runTest {
        fails("Nothing was left") {
            subscribe("t")
            message()
        }
        assertEquals(60_000L, currentTime)
        val dead = WalletRelay("wss://relay.test", "p", "a", { 0L }) {
            object : RelayLine by side.Line() {
                override fun send(text: String) = Unit
            }
        }
        try {
            dead.connected(name) { subscribe("t") }
            fail("Nothing failed")
        } catch (e: IOException) {
            assertEquals("The relay did not answer irn_subscribe", e.message)
        }
        assertEquals(75_000L, currentTime)
    }
}
