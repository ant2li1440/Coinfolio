package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.Exchanges.BYBIT
import com.coinfolio.portfolio.data.Exchanges.Credentials
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.Exchanges.KeyNotReadOnly
import com.coinfolio.portfolio.data.Exchanges.STABLE
import com.coinfolio.portfolio.data.Exchanges.binanceSignature
import com.coinfolio.portfolio.data.Exchanges.explain
import com.coinfolio.portfolio.data.Exchanges.request
import com.coinfolio.portfolio.domain.UserTexts
import org.json.JSONArray
import org.json.JSONObject

private const val BYBIT_API = "https://api.bybit.com"
private const val RECV_WINDOW = "10000"
private const val HTTP_OK = 200

/** Bybit's codes for a product it does not offer this account, by its region or its kind. */
private val NOT_OFFERED = setOf("180004", "180024", "180027")

/**
 * Bybit with a read-only key: the unified trading account, the funding account and Earn, at USD prices
 * from USDT pairs. Every answer comes with HTTP 200 and says in "retCode" whether it worked.
 */
internal class BybitClient(private val c: Credentials) : Exchanges.Client {
    private var offset = 0L

    private fun syncClock() {
        val server = JSONObject(request("$BYBIT_API/v5/market/time", "GET", emptyMap(), BYBIT)).optLong("time")
        if (server > 0) offset = server - System.currentTimeMillis()
    }

    /** The "result" of a public GET of [path] with [query], which no key is sent with. */
    internal fun public(path: String, query: String): JSONObject =
        result(request("$BYBIT_API$path?$query", "GET", emptyMap(), BYBIT))

    /** The "result" of a signed GET of [path] with [query], or the error Bybit gave in its place. */
    internal fun signed(path: String, query: String = ""): JSONObject {
        if (offset == 0L) syncClock()
        val stamp = (System.currentTimeMillis() + offset).toString()
        val url = BYBIT_API + path + (if (query.isEmpty()) "" else "?$query")
        val body = request(url, "GET", mapOf(
            "X-BAPI-API-KEY" to c.key, "X-BAPI-TIMESTAMP" to stamp, "X-BAPI-RECV-WINDOW" to RECV_WINDOW,
            "X-BAPI-SIGN" to signature(stamp, c.key, query, c.secret), "X-BAPI-SIGN-TYPE" to "2"), BYBIT)
        return result(body)
    }

    /** [signed] for an earn product; empty in an account Bybit does not offer it to. */
    internal fun offered(path: String, query: String): JSONObject = try {
        signed(path, query)
    } catch (e: ExchangeException) {
        if (e.code in NOT_OFFERED) JSONObject() else throw e
    }

    override fun verify() {
        syncClock()
        if (!readOnly(signed("/v5/user/query-api"))) {
            throw KeyNotReadOnly(UserTexts.get(R.string.exchange_bybit_not_read_only))
        }
    }

    override fun balances(): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        val unified = signed("/v5/account/wallet-balance", "accountType=UNIFIED").optJSONArray("list") ?: JSONArray()
        for (i in 0 until unified.length()) out.add(unified.optJSONObject(i)?.optJSONArray("coin"), "walletBalance")
        out.add(signed("/v5/asset/transfer/query-account-coins-balance", "accountType=FUND").optJSONArray("balance"),
            "walletBalance")
        return out
    }

    override fun earn(): List<EarnSource> = BybitEarn(this).sources()

    override fun rewards(): List<RewardSource> = BybitRewards(this).sources()

    /** Adds each row of [list] that names a coin and holds a positive [amount] of it. */
    private fun MutableMap<String, Double>.add(list: JSONArray?, amount: String) {
        val rows = list ?: JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val asset = row.optString("coin"); val value = row.number(amount)
            if (asset.isNotEmpty() && value > 0 && value.isFinite()) this[asset] = (this[asset] ?: 0.0) + value
        }
    }

    /** USD prices from public USDT pairs (stablecoins at 1). */
    override fun prices(assets: Set<String>): Map<String, Double> {
        val body = request("$BYBIT_API/v5/market/tickers?category=spot", "GET", emptyMap(), BYBIT)
        val list = result(body).optJSONArray("list") ?: JSONArray()
        val usdt = HashMap<String, Double>()
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            val symbol = t.optString("symbol")
            val price = t.optString("lastPrice").toDoubleOrNull()
            if (symbol.endsWith("USDT") && price != null && price > 0) usdt[symbol.removeSuffix("USDT")] = price
        }
        return assets.mapNotNull { a -> (if (a in STABLE) 1.0 else usdt[a])?.let { a to it } }.toMap()
    }

    companion object {
        /** Bybit's code for a key without the permission a request needs: for the earn products, "Earn". */
        const val NO_PERMISSION = "10005"

        /** Hex HMAC-SHA256 of the time, key, receive window and query, as Bybit's V5 API signs a GET. */
        fun signature(timestamp: String, key: String, query: String, secret: String) =
            binanceSignature(timestamp + key + RECV_WINDOW + query, secret)

        /**
         * A Bybit key is read-only when Bybit says so ("readOnly": 1) and no permission it lists withdraws:
         * the second is only a safety net, a read-only key should never have it.
         */
        fun readOnly(info: JSONObject): Boolean {
            val permissions = info.optJSONObject("permissions") ?: JSONObject()
            val withdraws = permissions.keys().asSequence().any { name ->
                val granted = permissions.optJSONArray(name) ?: JSONArray()
                (0 until granted.length()).any { granted.optString(it).contains("withdraw", ignoreCase = true) }
            }
            return info.optInt("readOnly", 0) == 1 && !withdraws
        }

        /** The "result" of an answer whose "retCode" is 0; otherwise the error it gave. */
        private fun result(body: String): JSONObject {
            val json = JSONObject(body)
            if (json.optInt("retCode", -1) != 0) throw explain(BYBIT, HTTP_OK, body)
            return json.optJSONObject("result") ?: JSONObject()
        }
    }
}
