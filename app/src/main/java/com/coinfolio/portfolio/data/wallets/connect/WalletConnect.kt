package com.coinfolio.portfolio.data.wallets.connect

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Asks a wallet for its owner's addresses by WalletConnect 2, with [keys] made for this question, which [began] then.
 * The wallet gets [uri] by a link or from a QR code, finds the question ([proposal]) at the relay under the topic
 * [pairing], and answers there; when its owner agrees, both sides move to a topic of their own ([agreed]), where the
 * wallet tells the addresses ([told]). No way to ask the wallet for anything is requested («methods» is empty), what it
 * offers of its own accord is not looked at, and the connection is ended at once ([goodbye]).
 */
class WalletConnect(private val keys: ConnectionKeys, private val began: Long) {
    /** The topic of the question. */
    val pairing = SealedTopic(keys.derived("pairing"))

    /** This side's name for the relay: the seed of its Ed25519 key. It is another one for each connection. */
    fun side(): ByteArray = keys.derived("relay")

    /** When the wallet's owner can answer no more, in seconds. */
    private val ends = (began + ANSWERED_MILLIS) / THOUSAND

    /** The number the question is known by. */
    val id: Long = began * THOUSAND

    /** What the wallet needs to find the question and to read it. */
    fun uri(): String = "wc:${pairing.name}@2?expiryTimestamp=$ends&relay-protocol=irn&symKey=${pairing.key()}"

    /** The question itself, sealed: [card] is what the wallet shows of this app, [back] the link that leads here. */
    fun proposal(card: AppCard, back: String): String {
        val about = JSONObject().put("name", card.name).put("description", card.about).put("url", card.site)
            .put("icons", JSONArray().put(card.icon)).put("redirect", JSONObject().put("native", back))
        val networks = JSONObject()
        NETWORKS.forEach { (kind, chains) -> networks.put(kind, asked(chains.map { "$kind:$it" })) }
        val question = JSONObject().put("requiredNamespaces", JSONObject()).put("optionalNamespaces", networks)
            .put("relays", JSONArray().put(JSONObject().put("protocol", "irn")))
            .put("proposer", JSONObject().put("publicKey", hex(keys.public)).put("metadata", about))
            .put("expiryTimestamp", ends).put("pairingTopic", pairing.name).put("id", id)
        return pairing.seal(request(id, "wc_sessionPropose", question))
    }

    /** What the wallet answered with [message] under [pairing]; null when it is no answer to the question. */
    fun agreed(message: String): Agreed? = pairing.read(message)?.takeIf { it.optLong("id") == id }?.let { said ->
        val theirs = said.optJSONObject("result")?.optString("responderPublicKey")
        when {
            said.has("error") -> Agreed.No(refused(said.optJSONObject("error")))
            theirs != null && session(theirs) != null -> Agreed.Yes(theirs)
            else -> null
        }
    }

    /** The topic shared with the wallet whose key is [theirs]; null when that is no key. */
    fun session(theirs: String): SealedTopic? = unhex(theirs)?.let {
        try {
            // HKDF-SHA256 without salt or purpose, as WalletConnect has it, one block of it.
            SealedTopic(hmac(hmac(ByteArray(KEY_BYTES), keys.shared(it)), byteArrayOf(1)))
        } catch (_: IllegalStateException) {
            // A key that is none: X25519 refuses it.
            null
        }
    }

    /**
     * The addresses the wallet whose key is [theirs] told with [message] under [session]; null when it tells something
     * else, or names another key as its own.
     */
    fun told(session: SealedTopic, theirs: String, message: String): Told? =
        session.read(message)?.takeIf { it.optString("method") == "wc_sessionSettle" && by(theirs, it) }?.let { said ->
            val networks = said.optJSONObject("params")?.optJSONObject("namespaces")
            val addresses = NETWORKS.keys.flatMap { kind -> addresses(kind, networks?.optJSONObject(kind)) }
            val answer = if (addresses.isEmpty()) {
                WalletAnswer.Failed("the wallet answered without an address")
            } else {
                WalletAnswer.Shown(addresses)
            }
            Told(said.optLong("id"), answer)
        }

    /** What tells the wallet that its addresses came. */
    fun thanks(session: SealedTopic, told: Told): String =
        session.seal(JSONObject().put("id", told.id).put("jsonrpc", "2.0").put("result", true).toString())

    /** What tells the wallet that the connection is over. */
    fun goodbye(session: SealedTopic): String {
        val why = JSONObject().put("code", OVER).put("message", "User disconnected.")
        return session.seal(request(id + 1, "wc_sessionDelete", why))
    }

    /** The owner's word: agreed, with the wallet's key [Yes.theirs], or not. */
    sealed interface Agreed {
        data class Yes(val theirs: String) : Agreed
        data class No(val answer: WalletAnswer) : Agreed
    }

    /** The wallet's message [id] with its [answer]. */
    class Told(val id: Long, val answer: WalletAnswer)

    private fun refused(error: JSONObject?): WalletAnswer {
        val code = error?.optInt("code") ?: 0
        val no = code == REFUSED || code == REFUSED_BEFORE
        return if (no) WalletAnswer.Refused else WalletAnswer.Failed("the wallet answered $code")
    }

    /** The addresses of the networks of [kind] among those the wallet shows, each once. */
    private fun addresses(kind: String, shown: JSONObject?): List<String> = try {
        val listed = shown?.optJSONArray("accounts") ?: JSONArray()
        val accounts = (0 until listed.length()).map { listed.getString(it) }
        val known = NETWORKS.getValue(kind)
        // «network:chain:address»: one address of Ethereum's kind comes once for each of its networks.
        accounts.map { it.split(':') }.filter { it.size == ACCOUNT_PARTS && it[0] == kind && it[1] in known }
            .map { it[2] }.distinctBy { if (kind == EVM) it.lowercase() else it }
    } catch (_: JSONException) {
        emptyList()
    }

    companion object {
        /** How long the wallet's owner has to answer: the relay keeps what is left there no longer. */
        const val ANSWERED_MILLIS = 5 * 60_000L
        private const val THOUSAND = 1_000L

        /** WalletConnect's code for a connection its user ended. */
        private const val OVER = 6_000

        /** Its codes for an owner who said no: of now, and of wallets that answer as before. */
        private const val REFUSED = 5_000
        private const val REFUSED_BEFORE = 4_001
        private const val ACCOUNT_PARTS = 3
        private const val KEY_BYTES = 32
        private const val EVM = "eip155"

        /**
         * The networks asked about, by WalletConnect's names of them. Bitcoin is not among them: a wallet would tell
         * the first address of many, and the others would be missed.
         */
        private val NETWORKS = mapOf(
            EVM to listOf("1", "56", "137", "42161", "10", "8453", "43114", "59144", "324"),
            "solana" to listOf("5eykt4UsFv8P8NJdTREpY1vzqKqZKvdp"),
            "tron" to listOf("0x2b6653dc"),
        )

        /** Whether the settled session [said] is of the wallet whose key is [theirs], if it tells whose it is. */
        private fun by(theirs: String, said: JSONObject): Boolean {
            val key = said.optJSONObject("params")?.optJSONObject("controller")?.optString("publicKey").orEmpty()
            return key.isEmpty() || key.equals(theirs, ignoreCase = true)
        }

        private fun asked(chains: List<String>) =
            JSONObject().put("chains", JSONArray(chains)).put("methods", JSONArray()).put("events", JSONArray())

        private fun request(id: Long, method: String, params: JSONObject): String =
            JSONObject().put("id", id).put("jsonrpc", "2.0").put("method", method).put("params", params).toString()
    }
}
