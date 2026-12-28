package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Base58
import java.net.URLEncoder
import org.json.JSONException
import org.json.JSONObject

/**
 * Asks Phantom for the owner's Solana address by its links: [request] opens Phantom, its owner agrees or not, and
 * Phantom opens the link back with the answer sealed for [keys] alone. Phantom is asked for nothing but to connect: the
 * session it answers with, which signing would need, is dropped unread.
 */
class PhantomLink(private val keys: ConnectionKeys) {
    /** The link that opens Phantom, which then opens [back]; [site] is the page that tells it which app asks. */
    fun request(site: String, back: String): String = CONNECT +
        "?app_url=${encoded(site)}" +
        "&dapp_encryption_public_key=${Base58.encode(keys.public)}" +
        "&redirect_link=${encoded(back)}&cluster=mainnet-beta"

    /** What Phantom answers with the [parameter]s of the link back. */
    fun answer(parameter: (String) -> String?): WalletAnswer {
        val code = parameter("errorCode")
        return when {
            code == REFUSED -> WalletAnswer.Refused
            code != null -> WalletAnswer.Failed("Phantom answered $code")
            else -> address(parameter)?.let { WalletAnswer.Shown(listOf(it)) }
                ?: WalletAnswer.Failed("Phantom's answer could not be read")
        }
    }

    private fun address(parameter: (String) -> String?): String? {
        val theirs = bytes(parameter("phantom_encryption_public_key"))?.takeIf { it.size == KEY_BYTES }
        val nonce = bytes(parameter("nonce"))
        val data = bytes(parameter("data"))
        if (theirs == null || nonce == null || data == null) return null
        return try {
            val told = NaclBox(keys, theirs).open(data, nonce)
            told?.let { JSONObject(String(it, Charsets.UTF_8)).getString("public_key") }
        } catch (_: JSONException) {
            null
        } catch (_: IllegalStateException) {
            // A key that is none: X25519 refuses it.
            null
        }
    }

    private fun bytes(text: String?): ByteArray? = text?.takeIf { it.length <= LONGEST }?.let { Base58.decode(it) }

    private companion object {
        const val CONNECT = "https://phantom.app/ul/v1/connect"

        /** Phantom's code for «the user rejected the request». */
        const val REFUSED = "4001"
        const val KEY_BYTES = 32

        /** Longer than any answer to a connection: Base58 of a long text takes long to read. */
        const val LONGEST = 4_096

        fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")
    }
}
