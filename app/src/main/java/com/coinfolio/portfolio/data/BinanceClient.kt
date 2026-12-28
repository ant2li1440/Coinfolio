package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.Exchanges.BINANCE
import com.coinfolio.portfolio.data.Exchanges.Credentials
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.Exchanges.KeyNotReadOnly
import com.coinfolio.portfolio.data.Exchanges.STABLE
import com.coinfolio.portfolio.data.Exchanges.binanceReadOnly
import com.coinfolio.portfolio.data.Exchanges.binanceSignature
import com.coinfolio.portfolio.data.Exchanges.request
import com.coinfolio.portfolio.domain.UserTexts
import org.json.JSONArray
import org.json.JSONObject

private const val BINANCE_API = "https://api.binance.com"

/** Binance with a read-only key: spot, funding and Simple Earn balances, USD prices from USDT pairs. */
internal class BinanceClient(private val c: Credentials) : Exchanges.Client {
    private var offset = 0L

    private fun syncClock() {
        val time = request("$BINANCE_API/api/v3/time", "GET", emptyMap(), BINANCE)
        val server = JSONObject(time).optLong("serverTime")
        if (server > 0) offset = server - System.currentTimeMillis()
    }

    /** A signed GET of [path] with [params], at the server's time. */
    internal fun get(path: String, params: String): String {
        if (offset == 0L) syncClock()
        return signed("GET", path, params)
    }

    /** Every pair Binance has a price for, as it names them ("BTCUSDT"). */
    internal fun symbols(): Set<String> {
        val all = JSONArray(request("$BINANCE_API/api/v3/ticker/price", "GET", emptyMap(), BINANCE))
        return (0 until all.length()).mapTo(HashSet()) { all.getJSONObject(it).optString("symbol") }
    }

    private fun signed(method: String, path: String, params: String = ""): String {
        val query = (if (params.isEmpty()) "" else "$params&") +
            "recvWindow=10000&timestamp=${System.currentTimeMillis() + offset}"
        val url = "$BINANCE_API$path?$query&signature=${binanceSignature(query, c.secret)}"
        return request(url, method, mapOf("X-MBX-APIKEY" to c.key), BINANCE)
    }

    override fun verify() {
        syncClock()
        val restrictions = JSONObject(signed("GET", "/sapi/v1/account/apiRestrictions"))
        if (!binanceReadOnly(restrictions)) {
            throw KeyNotReadOnly(UserTexts.get(R.string.exchange_binance_not_read_only))
        }
    }

    override fun balances(): Map<String, Double> {
        if (offset == 0L) syncClock()
        val out = LinkedHashMap<String, Double>()
        fun add(asset: String, amount: Double) {
            if (amount > 0 && amount.isFinite()) out[asset] = (out[asset] ?: 0.0) + amount
        }
        val account = JSONObject(signed("GET", "/api/v3/account", "omitZeroBalances=true"))
        val spot = account.optJSONArray("balances") ?: JSONArray()
        for (i in 0 until spot.length()) {
            val b = spot.getJSONObject(i)
            val asset = b.optString("asset")
            // "LD…" are flexible-earn receipts; the earn positions below count those coins.
            if (asset.isEmpty() || asset.startsWith("LD")) continue
            add(asset, b.number("free") + b.number("locked"))
        }
        val funding = JSONArray(signed("POST", "/sapi/v1/asset/get-funding-asset"))
        for (i in 0 until funding.length()) {
            val b = funding.getJSONObject(i)
            add(b.optString("asset"), listOf("free", "locked", "freeze").sumOf { b.number(it) })
        }
        // Simple Earn is optional: an account without it simply has no positions.
        try {
            val flexible = JSONObject(signed("GET", "/sapi/v1/simple-earn/flexible/position", "size=100"))
                .optJSONArray("rows") ?: JSONArray()
            for (i in 0 until flexible.length()) {
                flexible.getJSONObject(i).let { add(it.optString("asset"), it.number("totalAmount")) }
            }
            val locked = JSONObject(signed("GET", "/sapi/v1/simple-earn/locked/position", "size=100"))
                .optJSONArray("rows") ?: JSONArray()
            for (i in 0 until locked.length()) {
                locked.getJSONObject(i).let { add(it.optString("asset"), it.number("amount")) }
            }
        } catch (ignored: ExchangeException) {}
        return out
    }

    /** USD prices from public USDT pairs (stablecoins at 1). */
    override fun prices(assets: Set<String>): Map<String, Double> {
        val all = JSONArray(request("$BINANCE_API/api/v3/ticker/price", "GET", emptyMap(), BINANCE))
        val usdt = HashMap<String, Double>()
        for (i in 0 until all.length()) {
            val t = all.getJSONObject(i); val symbol = t.optString("symbol")
            if (symbol.endsWith("USDT")) {
                t.optString("price").toDoubleOrNull()?.let { if (it > 0) usdt[symbol.removeSuffix("USDT")] = it }
            }
        }
        return assets.mapNotNull { a -> (if (a in STABLE) 1.0 else usdt[a])?.let { a to it } }.toMap()
    }
}
