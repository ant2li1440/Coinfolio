package com.coinfolio.portfolio.data.wallets.connect

import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

/**
 * A connection asked for and not answered yet: which [app] was asked, with which [keys], for the connected wallet
 * [owner] (null for a new one), and when it [began]; [peer] is the key of the wallet whose owner agreed, once it is
 * known, where the answer comes in two parts. It is kept while the wallet's app is open over this one, which the phone
 * may close meanwhile.
 */
class PendingConnection(
    val app: WalletApp,
    val keys: ConnectionKeys,
    val owner: String?,
    val began: Long,
    val peer: String? = null,
) {
    /** The same connection with the wallet whose key is [theirs]. */
    fun with(theirs: String) = PendingConnection(app, keys, owner, began, theirs)

    /** Whether [other] is this connection, whatever is known of it. */
    fun same(other: PendingConnection?): Boolean = other != null && other.keys.secret().contentEquals(keys.secret())

    /** The connection as it is kept. */
    fun text(): String = JSONObject().put(APP, app.name).put(SECRET, Base64.getEncoder().encodeToString(keys.secret()))
        .put(BEGAN, began).putOpt(OWNER, owner).putOpt(PEER, peer).toString()

    companion object {
        private const val APP = "app"
        private const val SECRET = "secret"
        private const val OWNER = "owner"
        private const val BEGAN = "began"
        private const val PEER = "peer"

        /** The connection kept as [text]; null for none and for one that cannot be read. */
        fun of(text: String?): PendingConnection? = try {
            if (text.isNullOrEmpty()) null else read(JSONObject(text))
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            // Not Base64, or a key of another length.
            null
        }

        private fun read(json: JSONObject): PendingConnection? {
            val app = WalletApp.entries.firstOrNull { it.name == json.getString(APP) } ?: return null
            val secret = Base64.getDecoder().decode(json.getString(SECRET))
            val (owner, peer) = listOf(OWNER, PEER).map { if (json.has(it)) json.getString(it) else null }
            return PendingConnection(app, ConnectionKeys(secret), owner, json.getLong(BEGAN), peer)
        }
    }
}
