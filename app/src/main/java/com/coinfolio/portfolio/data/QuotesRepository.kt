package com.coinfolio.portfolio.data

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Where prices come from; the tests use fakes. Every call blocks and may throw [IOException]. */
interface QuoteSources {
    @Throws(IOException::class)
    fun markets(ids: Set<String>): CoinGeckoClient.MarketSnapshot

    /** Public Binance/OKX tickers for coins CoinGecko did not price; failures give an empty map. */
    fun exchangePrices(ids: Set<String>): Map<String, Double>

    @Throws(IOException::class)
    fun fiatRates(): Map<String, Double>
}

/** The real sources: CoinGecko, then public exchange tickers. */
object LiveQuoteSources : QuoteSources {
    override fun markets(ids: Set<String>): CoinGeckoClient.MarketSnapshot = CoinGeckoClient.markets(ids)
    override fun exchangePrices(ids: Set<String>): Map<String, Double> = ExchangePrices.prices(ids)
    override fun fiatRates(): Map<String, Double> = CoinGeckoClient.fiatRates()
}

/**
 * One refresh: [snapshot] holds the prices found (null when no source answered), [failure] the
 * CoinGecko error unless the exchanges covered every coin, [fiat] the display-currency rates
 * (null when they could not be loaded; the cached ones stay).
 */
data class QuoteFetch(val snapshot: CoinGeckoClient.MarketSnapshot?, val failure: String?,
                      val fiat: Map<String, Double>?)

/** Quotes saved on the device by the last refresh; [time] is when they were fetched (epoch ms). */
data class QuoteCache(val prices: Map<String, Double>, val ranks: Map<String, Int>, val time: Long)

/**
 * Coin prices: fetched off the main thread with coroutines, and cached on the device in the
 * same preference file and key ("quotes") and JSON format as before.
 */
class QuotesRepository(
    private val context: Context,
    private val sources: QuoteSources = LiveQuoteSources,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val device get() = context.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE)

    suspend fun fetch(ids: Set<String>): QuoteFetch = withContext(io) {
        var fresh: CoinGeckoClient.MarketSnapshot? = null
        var failure: String? = null
        try {
            fresh = sources.markets(ids)
        } catch (e: IOException) {
            failure = e.message
        }
        // Coins CoinGecko did not price (or all of them, if it failed): public Binance/OKX tickers.
        val unpriced = ids - (fresh?.prices?.keys ?: emptySet())
        if (unpriced.isNotEmpty()) {
            val extra = sources.exchangePrices(unpriced)
            if (extra.isNotEmpty()) {
                val prices = (fresh?.prices ?: emptyMap()) + extra
                fresh = CoinGeckoClient.MarketSnapshot(prices, fresh?.ranks ?: emptyMap())
                if (failure != null && extra.keys.containsAll(ids)) failure = null
            }
        }
        // Display-currency rates ride along with the quotes; a failure keeps the cached ones.
        val fiat = try { sources.fiatRates().takeIf { it.isNotEmpty() } } catch (e: IOException) { null }
        QuoteFetch(fresh, failure, fiat)
    }

    suspend fun loadCache(): QuoteCache? = withContext(io) { parseCache(device.getString(KEY, "{}") ?: "{}") }

    fun saveCache(prices: Map<String, Double>, ranks: Map<String, Int>, time: Long) {
        try {
            val cache = JSONObject().put("time", time).put("values", JSONObject(prices)).put("ranks", JSONObject(ranks))
            device.edit().putString(KEY, cache.toString()).apply()
        } catch (ignored: JSONException) {
            // A price that JSON cannot hold (never from the sources) leaves the previous cache.
        }
    }

    /** Runs [fetch] in [owner]'s scope (cancelled with it) and hands the result to [done] on the main thread. */
    fun fetchIn(owner: LifecycleOwner, ids: Set<String>, done: Consumer<QuoteFetch>): Job =
        owner.lifecycleScope.launch { done.accept(fetch(ids)) }

    /** Runs [loadCache] in [owner]'s scope; [done] gets null for an empty or damaged cache. */
    fun loadCacheIn(owner: LifecycleOwner, done: Consumer<QuoteCache?>): Job =
        owner.lifecycleScope.launch { done.accept(loadCache()) }

    companion object {
        private const val KEY = "quotes"

        /** Reads the cache, keeping only valid coin ids, finite positive prices and whole positive ranks. */
        @JvmStatic fun parseCache(raw: String): QuoteCache? = try {
            val saved = JSONObject(raw)
            val prices = LinkedHashMap<String, Double>()
            saved.optJSONObject("values")?.let { values ->
                for (id in values.keys()) {
                    val source = values.get(id)
                    if (source !is Number || !Portfolio.validCoinId(id)) continue
                    val price = source.toDouble()
                    if (price.isFinite() && price > 0) prices[id] = price
                }
            }
            val ranks = LinkedHashMap<String, Int>()
            saved.optJSONObject("ranks")?.let { stored ->
                for (id in stored.keys()) {
                    val source = stored.get(id)
                    if (source !is Number || !Portfolio.validCoinId(id)) continue
                    val rank = source.toDouble()
                    if (rank > 0 && rank <= Int.MAX_VALUE && rank == Math.rint(rank)) ranks[id] = rank.toInt()
                }
            }
            QuoteCache(prices, ranks, saved.optLong("time", 0))
        } catch (damaged: JSONException) {
            null // the next response replaces a damaged cache
        }
    }
}
