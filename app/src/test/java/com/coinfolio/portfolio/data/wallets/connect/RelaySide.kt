package com.coinfolio.portfolio.data.wallets.connect

import java.io.IOException
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject

/**
 * WalletConnect's relay and a wallet at it, in a test: the relay keeps what is left under a topic for whoever
 * subscribes to it, and hands it over until that is acknowledged; the wallet reads the question by its link and answers
 * as the protocol's own library does.
 */
internal class RelaySide {
    /** The addresses the lines were opened with; whether one can be opened, and what each question is refused with. */
    val opened = mutableListOf<String>()
    var reachable = true
    var refusal: JSONObject? = null

    /** While the relay is slow, what it answers is held back. */
    var slow = false
        set(value) {
            field = value
            if (!value) held.forEach { it() }.also { held.clear() }
        }
    private val held = mutableListOf<() -> Unit>()

    /** Everything the app asked the relay for: the method and its parameters. */
    val asked = mutableListOf<Pair<String, JSONObject>>()

    /** The lines open now. */
    val lines = mutableListOf<Line>()
    private val kept = mutableMapOf<String, MutableList<Pair<Long, String>>>()
    private val keys = ConnectionKeys(ByteArray(32) { (it + 1).toByte() })
    private var last = 100L

    fun relay(clock: () -> Long = { 1_700_000_000_000 }) =
        WalletRelay("wss://relay.test", "p".repeat(32), "app.test", clock, ::open)

    private fun open(url: String): RelayLine {
        if (!reachable) throw IOException("no network")
        opened += url
        return Line().also { lines += it }
    }

    /** Leaves [text] under [topic], as the other side does. */
    fun leave(topic: String, text: String) {
        val message = ++last to text
        kept.getOrPut(topic) { mutableListOf() } += message
        lines.filter { topic in it.topics }.forEach { it.hand(topic, message) }
    }

    /** The question the wallet reads by [uri], once the app left it. */
    fun question(uri: String): JSONObject {
        check(uri.startsWith("wc:")) { uri }
        val topic = pairing(uri)
        val left = asked.last { it.first == "wc_proposeSession" }.second
        check(left.getString("pairingTopic") == topic.name) { "Left under another topic" }
        return JSONObject(topic.open(left.getString("sessionProposal"))!!)
    }

    /** The wallet's owner agrees to what [uri] asks and shows [accounts], by their networks' kinds. */
    fun agree(uri: String, accounts: Map<String, List<String>>) {
        accept(uri)
        settle(uri, accounts)
    }

    /** The first part of the agreement: the wallet's key. */
    fun accept(uri: String) = accept(uri, keys)

    /** Somebody else who saw the code of [uri] agrees to it too, with keys of their own. */
    fun intrude(uri: String) = accept(uri, ConnectionKeys(ByteArray(32) { 42 }))

    private fun accept(uri: String, with: ConnectionKeys) =
        answer(uri, JSONObject().put("result", JSONObject().put("responderPublicKey", hex(with.public))))

    /** The second part of it: the addresses, under the topic of the two. */
    fun settle(uri: String, accounts: Map<String, List<String>>) {
        val networks = JSONObject()
        accounts.forEach { (kind, listed) -> networks.put(kind, JSONObject().put("accounts", JSONArray(listed))) }
        val said = JSONObject().put("id", SETTLED).put("jsonrpc", "2.0").put("method", "wc_sessionSettle")
            .put("params", JSONObject().put("namespaces", networks))
        session(uri).let { leave(it.name, it.seal(said.toString())) }
    }

    /** The wallet's owner says no with [code]. */
    fun refuse(uri: String, code: Int) = answer(uri, JSONObject().put("error", JSONObject().put("code", code)))

    /** What the app left under the topic of the two, read: each message's tag and text. */
    fun heard(uri: String): List<Pair<Int, JSONObject>> {
        val topic = session(uri)
        return asked.filter { (method, about) -> method == "irn_publish" && about.getString("topic") == topic.name }
            .map { (_, about) -> about.getInt("tag") to JSONObject(topic.open(about.getString("message"))!!) }
    }

    private fun answer(uri: String, said: JSONObject) =
        pairing(uri).let { leave(it.name, it.seal(said.put("id", question(uri).getLong("id")).toString())) }

    private fun session(uri: String): SealedTopic {
        val theirs = question(uri).getJSONObject("params").getJSONObject("proposer").getString("publicKey")
        return WalletConnect(keys, 0).session(theirs)!!
    }

    private fun pairing(uri: String) = SealedTopic(unhex(uri.substringAfter("symKey=").substringBefore('&'))!!)

    /** The app's line to this relay. */
    inner class Line : RelayLine {
        val topics = mutableListOf<String>()
        val acknowledged = mutableListOf<Long>()
        private val said = Channel<String>(Channel.UNLIMITED)

        override suspend fun next(): String = said.receive()

        override fun close() {
            lines -= this
        }

        /** The line breaks, as it does when the network is gone. */
        fun breaks() {
            said.close(IOException("broken"))
        }

        /** The relay says [text]. */
        fun say(text: String) {
            said.trySend(text)
        }

        fun hand(topic: String, message: Pair<Long, String>) {
            val data = JSONObject().put("topic", topic).put("message", message.second)
            val params = JSONObject().put("id", topic).put("data", data)
            val said = JSONObject().put("id", message.first).put("method", "irn_subscription")
            say(said.put("params", params).toString())
        }

        override fun send(text: String) {
            val asked = JSONObject(text)
            if (asked.has("result")) {
                acknowledged += asked.getLong("id")
                kept.values.forEach { left -> left.removeAll { it.first == asked.getLong("id") } }
                return
            }
            val (method, about) = asked.getString("method") to asked.getJSONObject("params")
            this@RelaySide.asked += method to about
            val answer = JSONObject().put("id", asked.get("id")).put("jsonrpc", "2.0")
            val said = (refusal?.let { answer.put("error", it) } ?: answer.put("result", true)).toString()
            if (slow) held += { say(said) } else say(said)
            if (method == "irn_subscribe") {
                val topic = about.getString("topic").also { topics += it }
                kept[topic].orEmpty().forEach { hand(topic, it) }
            }
        }
    }

    companion object {
        /** The number of the wallet's message with the addresses. */
        const val SETTLED = 77L
    }
}
