package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.ExtendedKey
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Asks Trezor Suite for the public keys of the owner's first accounts by Trezor's links: [request] opens Suite, its
 * owner connects the Trezor and agrees or not, and Suite opens the link back with the answer. Nothing but public keys
 * is asked for. The answer is not sealed: whoever opens the link back can read it, so it is asked for only while this
 * app alone does. [keys] only name the question, so that a link nobody asked for is told from its answer.
 */
class TrezorLink(keys: ConnectionKeys) {
    private val id = keys.public.joinToString("") { "%02x".format(it) }

    /**
     * The first account of each kind Suite offers, by its [path], in the network it calls [coin]. Its [title] is what
     * the account is followed under, as Suite calls it.
     */
    private enum class Account(val path: String, val coin: String, val title: String) {
        BITCOIN("84'/0'/0'", "btc", "Bitcoin"),
        TAPROOT("86'/0'/0'", "btc", "Bitcoin Taproot"),
        NESTED("49'/0'/0'", "btc", "Bitcoin Legacy SegWit"),
        LITECOIN("84'/2'/0'", "ltc", "Litecoin"),
        ETHEREUM("44'/60'/0'", "eth", "Ethereum"),
        ;

        /**
         * What is followed of the account whose public key is [key]: the key itself with the path that tells how its
         * addresses are written, or the one address Ethereum's accounts have. Null when it is no key.
         */
        fun followed(key: String): String? =
            if (this == ETHEREUM) ExtendedKey.read(key)?.child(0)?.child(0)?.ethereum() else "[$NO_MASTER/$path]$key"
    }

    /** The link that opens Suite, which then opens [back]; Suite shows its owner that [name] asks. */
    fun request(name: String, back: String): String {
        val accounts = JSONArray()
        for (one in Account.entries) accounts.put(JSONObject().put("path", "m/${one.path}").put("coin", one.coin))
        return "$ASK?method=getPublicKey&params=${encoded(JSONObject().put("bundle", accounts).toString())}" +
            "&callback=${encoded("$back?id=$id")}&appName=${encoded(name)}"
    }

    /** What Suite answers with the [parameter]s of the link back; null when it is no answer to this question. */
    fun answer(parameter: (String) -> String?): WalletAnswer? {
        if (parameter("id") != id) return null
        val told = parameter("response")?.takeIf { it.length <= LONGEST }
        return try {
            read(JSONObject(told.orEmpty()))
        } catch (_: JSONException) {
            UNREADABLE
        }
    }

    private fun read(answer: JSONObject): WalletAnswer {
        if (!answer.getBoolean("success")) return failure(answer)
        val keys = answer.getJSONArray("payload")
        val told = Account.entries.mapIndexedNotNull { index, account ->
            val key = keys.getJSONObject(index)
            val path = key.getString("serializedPath").removePrefix("m/").replace('h', '\'')
            account.followed(key.getString("xpub")).takeIf { path == account.path }?.let { it to account.title }
        }
        val whole = told.size == Account.entries.size
        return if (whole) WalletAnswer.Shown(told.map { it.first }, told.toMap()) else UNREADABLE
    }

    /** Suite of the tenth version says what went wrong beside «success», the ones before it inside the payload. */
    private fun failure(answer: JSONObject): WalletAnswer {
        val code = (answer.optJSONObject("error") ?: answer.optJSONObject("payload"))?.optString("code").orEmpty()
        return if (code in REFUSED) WalletAnswer.Refused else WalletAnswer.Failed("Trezor Suite answered «$code»")
    }

    private companion object {
        /** The tenth version of the links: the ninth ends with 2026. */
        const val ASK = "https://connect.trezor.io/10/deeplink/1/"

        /** The fingerprint of a master key that is not told. */
        const val NO_MASTER = "00000000"

        /** Suite's codes for an owner who said no, in the app or on the device. */
        val REFUSED = setOf(
            "Method_Cancel",
            "Method_Interrupted",
            "Method_PermissionsNotGranted",
            "Failure_ActionCancelled",
            "Failure_PinCancelled",
        )
        val UNREADABLE = WalletAnswer.Failed("Trezor Suite's answer could not be read")

        /** Longer than any answer with five keys. */
        const val LONGEST = 32_768

        fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }
}
