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
    private const val BINANCE = "https://data-api.binance.vision/api/v3/ticker/price"
    private const val OKX = "https://www.okx.com/api/v5/market/tickers?instType=SPOT"

    /** Coinbase (in dollars), then Binance, then OKX: fallback price providers for coins the main source missed. */
    @JvmStatic fun fallbacks(): List<PriceProvider> =
        listOf(CoinbasePrices.provider()) + fallbacks({ binanceUsdt(get(BINANCE)) }, { okxUsdt(get(OKX)) })

    /**
     * [fallbacks] that read the whole ticker lists from [binance] and [okx]; errors are passed on. Each price
     * names its exchange, and its quote time is the [clock] when the tickers arrived: a ticker list is the
     * exchange's prices of that moment.
     */
    @JvmStatic fun fallbacks(
        binance: () -> Map<String, Double>,
        okx: () -> Map<String, Double>,
        clock: () -> Long = System::currentTimeMillis,
    ): List<PriceProvider> = listOf(PriceSource.BINANCE to binance, PriceSource.OKX to okx).map { (source, tickers) ->
        PriceProvider { ids ->
            val prices = curated(ids, tickers)
            val at = clock()
            CoinGeckoClient.MarketSnapshot(prices, emptyMap(), prices.mapValues { source }, prices.mapValues { at })
        }
    }

    /**
     * The curated coins among [ids] → the price of their ticker in [tickers] (base ticker → USDT price).
     * [tickers] is read only when there is such a coin; an error in it is passed on.
     */
    @JvmStatic fun curated(ids: Collection<String>, tickers: () -> Map<String, Double>): Map<String, Double> {
        val bases = LinkedHashMap<String, String>()
        for (id in ids) BinanceHistoryClient.symbol(id)?.let { bases[id] = it.removeSuffix("USDT") }
        if (bases.isEmpty()) return emptyMap()
        val usdt = tickers()
        val out = LinkedHashMap<String, Double>()
        for ((id, base) in bases) usdt[base]?.let { out[id] = it }
        return out
    }

    /** Binance's ticker list: base ticker → price of its USDT pair, finite positive prices only. */
    @JvmStatic fun binanceUsdt(raw: String): Map<String, Double> = usdtPairs(JSONArray(raw), "symbol", "USDT", "price")

    /** OKX's spot tickers: base ticker → last price of its USDT pair, finite positive prices only. */
    @JvmStatic fun okxUsdt(raw: String): Map<String, Double> =
        usdtPairs(JSONObject(raw).optJSONArray("data") ?: JSONArray(), "instId", "-USDT", "last")

    /** Each row's pair named under [pair] that ends with [suffix] → its finite positive price under [price]. */
    private fun usdtPairs(rows: JSONArray, pair: String, suffix: String, price: String): Map<String, Double> {
        val usdt = HashMap<String, Double>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val name = row.optString(pair)
            val value = row.optString(price).toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
            if (value != null && name.endsWith(suffix)) usdt[name.removeSuffix(suffix)] = value
        }
        return usdt
    }

    /** The body of a 200 answer from [url], at most 6 MB; any other answer is an error. */
    internal fun get(url: String): String {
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
