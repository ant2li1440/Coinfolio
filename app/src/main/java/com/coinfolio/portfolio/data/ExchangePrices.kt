package com.coinfolio.portfolio.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/**
 * Live prices from public exchange tickers (no keys) for coins CoinGecko did not price.
 * Only curated CoinGecko id → ticker pairs are used, so a shared ticker never borrows
 * another token's price. Prices are USDT pairs, close to USD.
 */
object ExchangePrices {
    @JvmStatic fun prices(ids: Collection<String>): Map<String, Double> {
        val bases = LinkedHashMap<String, String>()
        for (id in ids) BinanceHistoryClient.symbol(id)?.let { bases[id] = it.removeSuffix("USDT") }
        if (bases.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Double>()
        try {
            val all = JSONArray(get("https://data-api.binance.vision/api/v3/ticker/price"))
            val usdt = HashMap<String, Double>()
            for (i in 0 until all.length()) all.getJSONObject(i).let { t ->
                val s = t.optString("symbol")
                if (s.endsWith("USDT")) {
                    t.optString("price").toDoubleOrNull()?.let { if (it > 0) usdt[s.removeSuffix("USDT")] = it }
                }
            }
            for ((id, base) in bases) usdt[base]?.let { out[id] = it }
        } catch (ignored: Exception) {}
        if (out.size < bases.size) try {
            val tickers = JSONObject(get("https://www.okx.com/api/v5/market/tickers?instType=SPOT"))
            val data = tickers.optJSONArray("data") ?: JSONArray()
            val usdt = HashMap<String, Double>()
            for (i in 0 until data.length()) data.getJSONObject(i).let { t ->
                val s = t.optString("instId")
                if (s.endsWith("-USDT")) {
                    t.optString("last").toDoubleOrNull()?.let { if (it > 0) usdt[s.removeSuffix("-USDT")] = it }
                }
            }
            for ((id, base) in bases) if (id !in out) usdt[base]?.let { out[id] = it }
        } catch (ignored: Exception) {}
        return out
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12_000; c.readTimeout = 12_000
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { input ->
                val out = ByteArrayOutputStream(); val buffer = ByteArray(16 * 1024); var total = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > 6 * 1024 * 1024) throw IOException("too large")
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            }
        } finally { c.disconnect() }
    }
}
