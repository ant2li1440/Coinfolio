package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.objects
import java.net.URLEncoder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Asks a TON wallet for its owner's address by TON Connect 2: [request] opens the wallet, or is shown as a QR code to
 * one on another phone, and the wallet leaves its answer, sealed for [keys] alone, at a bridge ([TonBridge]) that both
 * sides know. Only the address is asked for («ton_addr»), never a proof of it, which would be a signature.
 */
class TonConnect(private val keys: ConnectionKeys) {
    /** Which message box of the bridge is this app's. */
    val box: String = hex(keys.public)

    /**
     * The link that asks the wallet whose links begin with [wallet]; [manifest] is the page that tells it which app
     * asks, and [back] what it opens once its owner has answered, null to open nothing.
     */
    fun request(wallet: String, manifest: String, back: String?): String {
        val items = JSONArray().put(JSONObject().put("name", ADDRESS))
        val asked = JSONObject().put("manifestUrl", manifest).put("items", items).toString()
        val first = if ('?' in wallet) '&' else '?'
        return "$wallet${first}v=2&id=$box&r=${encoded(asked)}&ret=${encoded(back ?: "none")}"
    }

    /**
     * What the wallet with the box [from] answered with [message]; null for a message that is no answer to the
     * request, or that someone else sealed.
     */
    fun answer(from: String, message: String): WalletAnswer? = opened(from, message)?.let { told ->
        when (told.optString("event")) {
            "connect" -> shown(told.optJSONObject("payload"))
            "connect_error" -> refused(told.optJSONObject("payload"))
            else -> null
        }
    }

    /** What tells the wallet with the box [to] that the connection is over: a message for the bridge. */
    fun goodbye(to: String): String? = unhex(to)?.let { theirs ->
        val nonce = NaclBox.nonce()
        val said = JSONObject().put("method", "disconnect").put("params", JSONArray()).put("id", "1").toString()
        Base64.getEncoder().encodeToString(nonce + NaclBox(keys, theirs).seal(said.toByteArray(Charsets.UTF_8), nonce))
    }

    private fun opened(from: String, message: String): JSONObject? = try {
        val theirs = requireNotNull(unhex(from)) { "no box" }
        val bytes = Base64.getDecoder().decode(message)
        val nonce = bytes.copyOf(NaclBox.NONCE_BYTES)
        val sealed = bytes.copyOfRange(minOf(NaclBox.NONCE_BYTES, bytes.size), bytes.size)
        NaclBox(keys, theirs).open(sealed, nonce)?.let { JSONObject(String(it, Charsets.UTF_8)) }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        // A key that is none: X25519 refuses it.
        null
    } catch (_: JSONException) {
        null
    }

    /** The address among the [payload]'s items; an address of the test network is not one to follow. */
    private fun shown(payload: JSONObject?): WalletAnswer {
        val items = payload?.optJSONArray("items") ?: JSONArray()
        val item = try {
            items.objects().firstOrNull { it.optString("name") == ADDRESS }
        } catch (_: JSONException) {
            null
        }
        val address = item?.optString("address").orEmpty()
        return when {
            address.isEmpty() -> WalletAnswer.Failed("the wallet answered without an address")
            item?.optString("network") != MAIN_NETWORK -> WalletAnswer.Failed("an address of a test network")
            else -> WalletAnswer.Shown(listOf(address))
        }
    }

    private fun refused(payload: JSONObject?): WalletAnswer {
        val code = payload?.optInt("code", 0) ?: 0
        return if (code == REFUSED) WalletAnswer.Refused else WalletAnswer.Failed("the wallet answered $code")
    }

    private companion object {
        const val ADDRESS = "ton_addr"
        const val MAIN_NETWORK = "-239"

        /** TON Connect's code for «the user declined the connection». */
        const val REFUSED = 300
        const val KEY_BYTES = 32
        const val HEX = 16

        fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

        fun unhex(text: String): ByteArray? = text.takeIf { it.length == KEY_BYTES * 2 }
            ?.takeIf { it.all { char -> char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F' } }
            ?.chunked(2)?.map { it.toInt(HEX).toByte() }?.toByteArray()
    }
}
