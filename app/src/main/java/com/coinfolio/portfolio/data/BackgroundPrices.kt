package com.coinfolio.portfolio.data

/**
 * Prices for the refresh WorkManager runs while the app is closed (the widget and the daily summary): the same
 * providers in the same order as in the app — its price proxy or CoinGecko, then the exchanges.
 */
object BackgroundPrices {
    /** What one try got: [retry] asks WorkManager to try again later; else [fresh] (null: nothing found). */
    class Fetched(val retry: Boolean, val fresh: Map<String, DoubleArray>?)

    /**
     * Each price of [ids] found by [providers] with its 24-hour change in percent ({price, change}; change NaN when
     * its source gave none). While [mayRetry], an answer with nothing, or with the main source failed and some coin
     * left without a price, is tried again later; the last try takes whatever was found.
     */
    @JvmStatic fun fetch(providers: List<PriceProvider>, ids: Set<String>, mayRetry: Boolean): Fetched {
        val answer = PriceChain.ask(providers, ids)
        val found = answer.snapshot
        if (mayRetry && (found == null || answer.failure != null)) return Fetched(true, null)
        val fresh = found?.prices?.mapValues { (id, price) -> doubleArrayOf(price, found.changes[id] ?: Double.NaN) }
        return Fetched(false, fresh)
    }
}
