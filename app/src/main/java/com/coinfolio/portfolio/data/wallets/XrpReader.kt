package com.coinfolio.portfolio.data.wallets

import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads what an address holds on the XRP Ledger from a public server of it: XRP (`account_info`), the ledger's reserve
 * included, and the tokens issued to it (`account_lines`, page after page). A token is known by its currency and its
 * issuer. One [catalogue] knows is a holding; the others are only counted, and tokens the address issued itself
 * (written below zero) are its debt, not its coins. An answer that does not make sense is an [java.io.IOException],
 * never a made-up amount.
 */
class XrpReader(private val transport: WalletTransport, private val catalogue: TokenCatalogue) {
    /** What [address] (an address [WalletAddresses] accepted as the XRP Ledger's) holds. */
    fun read(address: String): NetworkReading.Read {
        val drops = SERVER.read("the account") {
            val result = ask("account_info", address, "")
            if (unused(result, address)) null else drops(result, address)
        }
        val held = if (drops == null) emptyMap() else SERVER.read("the tokens") { tokens(address) }
        return known(Network.XRP, drops ?: BigInteger.ZERO, held, catalogue)
    }

    /** Whether [result] says that nobody has ever sent XRP to [address]: it is not on the ledger and holds nothing. */
    private fun unused(result: JSONObject, address: String): Boolean =
        result.optString("error") == "actNotFound" && result.getString("account") == address

    private fun drops(result: JSONObject, address: String): BigInteger {
        succeeded(result)
        val account = result.getJSONObject("account_data")
        check(account.getString("Account") == address) { "another address" }
        return wholeOf(account.getString("Balance"), "Balance")
    }

    /** Every token issued to [address], by contract. */
    private fun tokens(address: String): Map<String, BigDecimal> {
        val held = LinkedHashMap<String, BigDecimal>()
        var marker = ""
        repeat(PAGES) {
            val result = ask("account_lines", address, ""","limit":$PAGE$marker""")
            succeeded(result)
            check(result.getString("account") == address) { "another address" }
            held += lines(result.getJSONArray("lines"))
            if (!result.has("marker")) return held
            marker = ""","marker":${JSONObject.quote(result.getString("marker"))}"""
        }
        error("more than ${PAGES * PAGE} tokens")
    }

    private fun lines(lines: JSONArray): Map<String, BigDecimal> = lines.objects()
        .associate { "${it.getString("currency")}.${it.getString("account")}" to amount(it.getString("balance")) }
        .filterValues { it.signum() > 0 }

    private fun amount(text: String): BigDecimal {
        check(AMOUNT.matches(text)) { "a balance of ${text.take(SHOWN)}" }
        return BigDecimal(text)
    }

    private fun succeeded(result: JSONObject) {
        check(result.optString("status") == "success") { "a refusal: ${result.optString("error").take(SHOWN)}" }
        check(result.getBoolean("validated")) { "a ledger not yet agreed on" }
    }

    /** The result of [method] about [address] in the last agreed ledger. [address] is Base58: nothing to escape. */
    private fun ask(method: String, address: String, more: String): JSONObject {
        val params = """{"account":"$address","ledger_index":"validated"$more}"""
        val reply = transport.post(ENDPOINT, """{"method":"$method","params":[$params]}""")
        return JSONObject(reply).getJSONObject("result")
    }

    private companion object {
        const val ENDPOINT = "https://xrplcluster.com/"
        const val SHOWN = 80

        /** The most tokens a server tells at once, and the most pages of them that are read. */
        const val PAGE = 400
        const val PAGES = 10
        val SERVER = NodeAnswer("xrplcluster.com")
        val AMOUNT = Regex("-?\\d{1,40}(\\.\\d{1,100})?([eE][-+]?\\d{1,3})?")
    }
}
