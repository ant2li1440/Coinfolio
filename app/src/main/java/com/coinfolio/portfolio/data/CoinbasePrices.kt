package com.coinfolio.portfolio.data

import org.json.JSONObject

/**
 * Live US-dollar prices from Coinbase Exchange's public statistics (no key): one request for all its pairs, each with
 * its last price and its «24 hour» open. A fallback for the coins the main source did not price, asked before
 * Binance and OKX: its pairs are in dollars, theirs in USDT. Only curated coins borrow a price (the exchanges'
 * CoinGecko id → ticker list, each checked against Coinbase's catalog), and a pair not traded in its 24-hour window
 * gives none.
 *
 * Coinbase counts that window in whole hours: its open is the price at the start of the hour that began 23 hours
 * before the current one (checked against its hourly candles), so the move covers 23 to 24 hours, not exactly 24.
 */
object CoinbasePrices {
    private const val STATS = "https://api.exchange.coinbase.com/products/stats"
    private const val USD = "-USD"
    private const val PERCENT = 100

    /** Curated coins whose ticker is another token on Coinbase: its GALA is the retired «Gala V1». */
    private val OTHER_TOKEN = setOf("gala")

    /** A pair's last price and its move over Coinbase's 24-hour window in percent (NaN when its open is unknown). */
    data class Quote(val price: Double, val change: Double)

    /** The live provider: Coinbase's statistics as they are now. */
    @JvmStatic fun provider(): PriceProvider = provider({ usd(ExchangePrices.get(STATS)) })

    /**
     * The provider that reads [stats] (base ticker → its USD pair's quote), only when one of the coins asked is a
     * curated one; an error in it is passed on. Each price names Coinbase and carries its 24-hour move, and its quote
     * time is the [clock] when the statistics arrived.
     */
    @JvmStatic fun provider(stats: () -> Map<String, Quote>, clock: () -> Long = System::currentTimeMillis) =
        PriceProvider { ids ->
            val bases = bases(ids)
            val usd = if (bases.isEmpty()) emptyMap() else stats()
            val at = clock()
            val quotes = LinkedHashMap<String, Quote>()
            for ((id, base) in bases) usd[base]?.let { quotes[id] = it }
            val prices = quotes.mapValues { it.value.price }
            CoinGeckoClient.MarketSnapshot(prices, emptyMap(), prices.mapValues { PriceSource.COINBASE },
                prices.mapValues { at }, quotes.mapValues { it.value.change })
        }

    /** The curated coins among [ids] that Coinbase may price → their base ticker. */
    private fun bases(ids: Collection<String>): Map<String, String> {
        val bases = LinkedHashMap<String, String>()
        for (id in ids) {
            if (id in OTHER_TOKEN) continue
            BinanceHistoryClient.symbol(id)?.let { bases[id] = it.removeSuffix("USDT") }
        }
        return bases
    }

    /**
     * Coinbase's statistics: base ticker → the last price and 24-hour move of its USD pair. Only pairs traded in the
     * window with a finite positive last price; the move is NaN when the open is not a finite positive number.
     */
    @JvmStatic fun usd(raw: String): Map<String, Quote> {
        val all = JSONObject(raw)
        val out = HashMap<String, Quote>()
        for (pair in all.keys()) {
            val day = all.optJSONObject(pair)?.optJSONObject("stats_24hour")
            val quote = day?.takeIf { pair.endsWith(USD) }?.let(::quote)
            if (quote != null) out[pair.removeSuffix(USD)] = quote
        }
        return out
    }

    /** A pair's statistics for its 24-hour window as a quote: none without trades or a finite positive last price. */
    private fun quote(day: JSONObject): Quote? {
        val last = positive(day, "last")
        if (last == null || positive(day, "volume") == null) return null
        val open = positive(day, "open")
        return Quote(last, if (open == null) Double.NaN else (last / open - 1) * PERCENT)
    }

    /** The number written as text under [key], when it is finite and above zero. */
    private fun positive(o: JSONObject, key: String): Double? =
        o.optString(key).toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
}
