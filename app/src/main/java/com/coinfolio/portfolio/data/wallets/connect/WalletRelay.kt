package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.Ed25519
import com.coinfolio.portfolio.data.wallets.Base58
import java.io.IOException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/**
 * WalletConnect's relay at [url]: a public server where an app and a wallet leave sealed messages for each other under
 * a topic. It lets in the apps of a [project] registered with it, and is told which [app] asks. [open] opens a line to
 * it, [clock] is the time.
 */
class WalletRelay(
    private val url: String,
    private val project: String,
    private val app: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val open: (String) -> RelayLine,
) {
    /**
     * What [talk] makes of a line to the relay, under the name the seed [side] gives; the line is closed after it. An
     * [IOException] when the relay cannot be reached, does not let the app in, or the line breaks.
     */
    suspend fun <T> connected(side: ByteArray, talk: suspend RelayTalk.() -> T): T =
        open("$url/?auth=${pass(side)}&projectId=$project&ua=$CLIENT&packageName=$app&useOnCloseEvent=true")
            .use { RelayTalk(it).talk() }

    /** What proves to the relay that this side is who it says: a JSON Web Token signed with its Ed25519 key. */
    private fun pass(side: ByteArray): String {
        val now = clock() / MILLIS
        val name = "did:key:z" + Base58.encode(ED25519_KEY + Ed25519.publicKey(side))
        val once = hex(ByteArray(ONCE_BYTES).also { SecureRandom().nextBytes(it) })
        val said = JSONObject().put("iss", name).put("sub", once).put("aud", url).put("iat", now)
            .put("exp", now + DAY_SECONDS)
        val signed = "${part(HEAD.toByteArray())}.${part(said.toString().toByteArray())}"
        return "$signed.${part(Ed25519.sign(side, signed.toByteArray()))}"
    }

    private fun part(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    companion object {
        /** The relay all wallets with WalletConnect know. */
        const val LIVE = "wss://relay.walletconnect.org"
        private const val HEAD = """{"alg":"EdDSA","typ":"JWT"}"""
        private const val MILLIS = 1_000L
        private const val DAY_SECONDS = 86_400L
        private const val ONCE_BYTES = 32

        /** What the relay is told of the app's client: the protocol's version and its own name. */
        private val CLIENT = URLEncoder.encode("wc-2/coinfolio-1/android", "UTF-8")

        /** Before an Ed25519 key in a «did:key» name. */
        private val ED25519_KEY = byteArrayOf(0xED.toByte(), 0x01)
    }
}

/** What is said on an open [line] to the relay: one question at a time, and the messages it hands over meanwhile. */
class RelayTalk(private val line: RelayLine) {
    private val waiting = ArrayDeque<Message>()
    private var asked = 0L

    /** A sealed [text] left under [topic]. */
    class Message(val topic: String, val text: String)

    /** Has the relay hand over what is and will be left under [topic]. */
    suspend fun subscribe(topic: String) {
        ask("irn_subscribe", JSONObject().put("topic", topic))
    }

    /** Leaves [text] under [topic] for [seconds]; [tag] tells the relay what kind of message it is. */
    suspend fun publish(topic: String, text: String, tag: Int, seconds: Int) {
        val message = JSONObject().put("topic", topic).put("message", text).put("ttl", seconds).put("tag", tag)
        ask("irn_publish", message.put("prompt", false))
    }

    /** Asks the relay for [method]; an [IOException] when it says no or nothing. */
    suspend fun ask(method: String, params: JSONObject) {
        val id = "${System.currentTimeMillis()}${"%06d".format(++asked)}"
        val question = JSONObject().put("id", id).put("jsonrpc", "2.0").put("method", method).put("params", params)
        line.send(question.toString())
        val answer = withTimeoutOrNull(ANSWER_MILLIS) {
            var said = next()
            while (said.has("method") || said.optString("id") != id) said = next()
            said
        }
        if (answer == null) throw IOException("The relay did not answer $method")
        if (answer.has("error")) throw IOException("The relay answered $method with ${answer.optJSONObject("error")}")
    }

    /**
     * The next message under the topics subscribed to, waited for; an [IOException] when none comes for a long time, so
     * that the caller sees whether it is waited for still and asks on a new line. What comes meanwhile is kept there.
     */
    suspend fun message(): Message {
        val message = withTimeoutOrNull(SILENCE_MILLIS) {
            while (waiting.isEmpty()) next()
            waiting.removeFirst()
        }
        return message ?: throw IOException("Nothing was left at the relay")
    }

    /** What the relay says next. A message it hands over is kept for [message], and the relay is told it came. */
    private suspend fun next(): JSONObject {
        val text = line.next()
        return try {
            val said = JSONObject(text)
            if (said.optString("method") == "irn_subscription") {
                if (waiting.size == MOST_WAITING) throw IOException("The relay said too much")
                val data = said.getJSONObject("params").getJSONObject("data")
                waiting += Message(data.getString("topic"), data.getString("message"))
                line.send(JSONObject().put("id", said.get("id")).put("jsonrpc", "2.0").put("result", true).toString())
            }
            said
        } catch (e: JSONException) {
            throw IOException("The relay said something unexpected", e)
        }
    }

    private companion object {
        const val ANSWER_MILLIS = 15_000L
        const val SILENCE_MILLIS = 60_000L

        /** More messages than a wallet leaves before one of them is read. */
        const val MOST_WAITING = 64
    }
}
