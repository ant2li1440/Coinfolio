package com.coinfolio.portfolio.data

import java.io.IOException

/**
 * One place coin prices in US dollars come from. [quotes] blocks and may throw; a coin the provider
 * cannot price is left out of its answer, never given zero or a guess. The answer says where each price
 * came from and, when known, when it was quoted.
 */
fun interface PriceProvider {
    @Throws(IOException::class)
    fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot
}

/** Where a coin's price came from; [key] names it in the device cache, [title] on screen (in every language). */
enum class PriceSource(val key: String, val title: String) {
    COINGECKO("coingecko", "CoinGecko"),
    COINBASE("coinbase", "Coinbase"),
    BINANCE("binance", "Binance"),
    OKX("okx", "OKX"),
    ;

    companion object {
        /** The source the cache names [key]; null for a name this version does not know. */
        @JvmStatic fun named(key: String?): PriceSource? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Asks price providers in turn, each only for the coins the ones before it left without a price.
 *
 * The first provider is the main source: its error is the refresh's failure unless the others priced
 * every coin, its answer counts even when it priced nothing, and its market-cap ranks and supplies are kept. The
 * others are fallbacks: an error or an empty answer from one leaves no trace, and only the coins it was asked
 * for are taken from it. Each price keeps the source, quote time and 24-hour change its provider gave it.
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
        val found = Found(first)
        for (fallback in providers.drop(1)) found.fill(ids, fallback)
        if (found.prices.isNotEmpty() && found.prices.keys.containsAll(ids)) failure = null
        val any = first != null || found.prices.isNotEmpty()
        return Answer(if (any) found.snapshot(first) else null, failure)
    }

    /** The prices gathered so far, with where, when and how each moved; starts from the main answer. */
    private class Found(first: CoinGeckoClient.MarketSnapshot?) {
        val prices = LinkedHashMap(first?.prices ?: emptyMap())
        private val sources = LinkedHashMap(first?.sources ?: emptyMap())
        private val quotedAt = LinkedHashMap(first?.quotedAt ?: emptyMap())
        private val changes = LinkedHashMap(first?.changes ?: emptyMap())

        /** Adds what [fallback] prices among the coins of [ids] still without a price; its error adds nothing. */
        fun fill(ids: Set<String>, fallback: PriceProvider) {
            val left = ids - prices.keys
            if (left.isEmpty()) return
            val answer = try {
                fallback.quotes(left)
            } catch (ignored: Exception) {
                return
            }
            for ((id, price) in answer.prices) if (id in left) take(id, price, answer)
        }

        private fun take(id: String, price: Double, answer: CoinGeckoClient.MarketSnapshot) {
            prices[id] = price
            answer.sources[id]?.let { sources[id] = it }
            answer.quotedAt[id]?.let { quotedAt[id] = it }
            answer.changes[id]?.let { changes[id] = it }
        }

        /** All of it with the ranks and the supplies [first] gave. */
        fun snapshot(first: CoinGeckoClient.MarketSnapshot?) = CoinGeckoClient.MarketSnapshot(
            prices, first?.ranks.orEmpty(), sources, quotedAt, changes, first?.supplies.orEmpty(),
        )
    }
}
