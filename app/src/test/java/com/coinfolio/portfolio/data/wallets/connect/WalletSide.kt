package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Base58
import java.net.URLDecoder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** The wallet's side of a connection in a test: reads what this app asks with a link, and answers it as wallets do. */
internal object WalletSide {
    /** What the wallets of the tests are told of the app that asks. */
    val CARD = AppCard(
        "The app", "An app", "https://app.test/", "https://app.test/icon.png", "https://app.test/m.json",
    )

    private val keys = ConnectionKeys(ByteArray(32) { (it + 1).toByte() })
    private val nonce = ByteArray(24) { it.toByte() }

    /** The parameters of [link], read as the wallet reads them. */
    fun parameters(link: String): Map<String, String> = link.substringAfter('?').split('&').associate { pair ->
        pair.substringBefore('=') to URLDecoder.decode(pair.substringAfter('='), "UTF-8")
    }

    /** What Phantom puts into the link back when it is asked with [asked] and its owner shows [address]. */
    fun phantom(asked: String, address: String): Map<String, String> {
        val app = Base58.decode(parameters(asked).getValue("dapp_encryption_public_key"))!!
        val said = JSONObject().put("public_key", address).put("session", "s").toString().toByteArray()
        return mapOf(
            "phantom_encryption_public_key" to Base58.encode(keys.public),
            "nonce" to Base58.encode(nonce),
            "data" to Base58.encode(NaclBox(keys, app).seal(said, nonce)),
        )
    }

    /** The bridge's stream with the answer of a TON wallet asked with [asked], whose owner shows [address]. */
    fun ton(asked: String, address: String): String {
        val item = JSONObject().put("name", "ton_addr").put("address", address).put("network", "-239")
        val payload = JSONObject().put("items", JSONArray().put(item))
        return stream(asked, JSONObject().put("event", "connect").put("payload", payload))
    }

    /** The bridge's stream with the refusal of a TON wallet asked with [asked]. */
    fun tonRefusal(asked: String): String {
        val payload = JSONObject().put("code", 300).put("message", "User declined")
        return stream(asked, JSONObject().put("event", "connect_error").put("payload", payload))
    }

    private fun stream(asked: String, event: JSONObject): String {
        val app = parameters(asked).getValue("id").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val sealed = NaclBox(keys, app).seal(event.toString().toByteArray(), nonce)
        val message = Base64.getEncoder().encodeToString(nonce + sealed)
        val from = keys.public.joinToString("") { "%02x".format(it) }
        return "event: heartbeat\n\ndata: {\"from\":\"$from\",\"message\":\"$message\"}\n\n"
    }
}
