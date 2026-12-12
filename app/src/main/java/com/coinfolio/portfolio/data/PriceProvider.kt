package com.coinfolio.portfolio.data

import java.io.IOException

/**
 * One place coin prices in US dollars come from. [quotes] blocks and may throw; a coin the provider
 * cannot price is left out of its answer, never given zero or a guess.
 */
fun interface PriceProvider {
    @Throws(IOException::class)
    fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot
}

/**
 * Asks price providers in turn, each only for the coins the ones before it left without a price.
 *
 * The first provider is the main source: its error is the refresh's failure unless the others priced
 * every coin, its answer counts even when it priced nothing, and its market-cap ranks are kept. The others
 * are fallbacks: an error or an empty answer from one leaves no trace, and only the coins it was asked
 * for are taken from it.
 */
object PriceChain {
    /** The prices found ([snapshot], null when no provider answered) and the main source's error, if any. */
    data class Answer(val snapshot: CoinGeckoClient.MarketSnapshot?, val failure: String?)

    @JvmStatic fun ask(providers: List<PriceProvider>, ids: Set<String>): Answer {
        val main = providers.firstOrNull() ?: return Answer(null, null)
        var failure: String? = null
        val first = try {
            main.quotes(ids)
        } catch (e: IOException) {
            failure = e.message
            null
        }
        val prices = LinkedHashMap(first?.prices ?: emptyMap())
        for (fallback in providers.drop(1)) fill(prices, ids, fallback)
        if (prices.isNotEmpty() && prices.keys.containsAll(ids)) failure = null
        val found = first != null || prices.isNotEmpty()
        return Answer(if (found) CoinGeckoClient.MarketSnapshot(prices, first?.ranks ?: emptyMap()) else null, failure)
    }

    /** Adds what [fallback] prices among the coins of [ids] still missing from [prices]; its error adds nothing. */
    private fun fill(prices: MutableMap<String, Double>, ids: Set<String>, fallback: PriceProvider) {
        val left = ids - prices.keys
        if (left.isEmpty()) return
        val found = try {
            fallback.quotes(left).prices
        } catch (ignored: Exception) {
            return
        }
        for ((id, price) in found) if (id in left) prices[id] = price
    }
}
