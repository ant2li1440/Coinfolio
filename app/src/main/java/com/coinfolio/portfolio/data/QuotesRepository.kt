package com.coinfolio.portfolio.data

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.BuildConfig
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
    /** Asked in this order by [PriceChain]: the first is the main source, the others fill its gaps. */
    val providers: List<PriceProvider>

    @Throws(IOException::class)
    fun fiatRates(): Map<String, Double>
}

/**
 * The real sources: CoinGecko (through Coinfolio's price proxy first when the build has its address), then public
 * Coinbase statistics and Binance and OKX tickers for the coins it did not price.
 */
object LiveQuoteSources : QuoteSources {
    override val providers: List<PriceProvider> = listOf(
        main(ProxyPrices.address(BuildConfig.PRICE_PROXY_URL), FirebaseAppCheckTokens) { CoinGeckoClient.markets(it) },
    ) + ExchangePrices.fallbacks()
    override fun fiatRates(): Map<String, Double> = CoinGeckoClient.fiatRates()

    /**
     * The main source: [coinGecko] itself when there is no price proxy ([proxy] null), else the proxy at [proxy]
     * (asked with [tokens] over [http]) and [coinGecko] when the proxy fails.
     */
    @JvmStatic fun main(
        proxy: String?,
        tokens: AppCheckTokens,
        http: ProxyHttp = LiveProxyHttp,
        coinGecko: PriceProvider,
    ): PriceProvider = if (proxy == null) coinGecko else ProxyPrices.orElse(ProxyPrices(proxy, tokens, http), coinGecko)
}

/**
 * One refresh: [snapshot] holds the prices found (null when no source answered), [failure] the
 * main source's error unless the others covered every coin, [fiat] the display-currency rates
 * (null when they could not be loaded; the cached ones stay).
 */
data class QuoteFetch(val snapshot: CoinGeckoClient.MarketSnapshot?, val failure: String?,
                      val fiat: Map<String, Double>?)

/**
 * Quotes saved on the device by the last refresh; [time] is when they were fetched (epoch ms), [sources] and
 * [quotedAt] where each price came from and when it was quoted (absent in caches of earlier versions). [kept] are
 * the coins that refresh did not price, whose earlier price is still here: each with when that price was fetched
 * (absent in caches of earlier versions, which kept none).
 */
data class QuoteCache(
    val prices: Map<String, Double>,
    val ranks: Map<String, Int>,
    val time: Long,
    val sources: Map<String, PriceSource> = emptyMap(),
    val quotedAt: Map<String, Long> = emptyMap(),
    val kept: Map<String, Long> = emptyMap(),
)

/**
 * Coin prices: fetched off the main thread with coroutines, and cached on the device in the
 * same preference file and key ("quotes") and JSON format as before, with three more keys
 * ("sources", "quotedAt", "kept") that earlier versions do not read.
 */
class QuotesRepository(
    private val context: Context,
    private val sources: QuoteSources = LiveQuoteSources,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val device get() = context.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE)

    suspend fun fetch(ids: Set<String>): QuoteFetch = withContext(io) {
        val prices = PriceChain.ask(sources.providers, ids)
        // Display-currency rates ride along with the quotes; a failure keeps the cached ones.
        val fiat = try { sources.fiatRates().takeIf { it.isNotEmpty() } } catch (e: IOException) { null }
        QuoteFetch(prices.snapshot, prices.failure, fiat)
    }

    suspend fun loadCache(): QuoteCache? = withContext(io) { parseCache(device.getString(KEY, "{}") ?: "{}") }

    @Suppress("LongParameterList") // the cache's own parts, each saved as it is
    fun saveCache(
        prices: Map<String, Double>,
        ranks: Map<String, Int>,
        time: Long,
        sources: Map<String, PriceSource> = emptyMap(),
        quotedAt: Map<String, Long> = emptyMap(),
        kept: Map<String, Long> = emptyMap(),
    ) {
        try {
            val cache = JSONObject().put("time", time).put("values", JSONObject(prices)).put("ranks", JSONObject(ranks))
                .put("sources", JSONObject(sources.mapValues { it.value.key })).put("quotedAt", JSONObject(quotedAt))
                .put("kept", JSONObject(kept))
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

        /**
         * Reads the cache, keeping only valid coin ids, finite positive prices, whole positive ranks, known
         * sources and whole positive quote times; a source, a quote time or the time of a kept price stays only for
         * a coin with a price.
         */
        @JvmStatic fun parseCache(raw: String): QuoteCache? = try {
            val saved = JSONObject(raw)
            val prices = saved.coins("values") { (it as? Number)?.toDouble()?.takeIf { p -> p.isFinite() && p > 0 } }
            QuoteCache(
                prices,
                saved.coins("ranks") { rank(it) },
                saved.optLong("time", 0),
                saved.coins("sources") { PriceSource.named(it as? String) }.filterKeys { it in prices },
                saved.coins("quotedAt") { moment(it) }.filterKeys { it in prices },
                saved.coins("kept") { moment(it) }.filterKeys { it in prices },
            )
        } catch (damaged: JSONException) {
            null // the next response replaces a damaged cache
        }

        /** The valid coin ids under [key] → their values that [read] accepts (gives non-null for). */
        private fun <T> JSONObject.coins(key: String, read: (Any) -> T?): Map<String, T> {
            val kept = LinkedHashMap<String, T>()
            val stored = optJSONObject(key) ?: return kept
            for (id in stored.keys()) {
                val value = read(stored.get(id))
                if (value != null && Portfolio.validCoinId(id)) kept[id] = value
            }
            return kept
        }

        private fun rank(value: Any): Int? {
            val rank = (value as? Number)?.toDouble() ?: return null
            return if (rank > 0 && rank <= Int.MAX_VALUE && rank == Math.rint(rank)) rank.toInt() else null
        }

        /** Epoch ms: a whole positive number that a double holds exactly. */
        private fun moment(value: Any): Long? {
            val at = (value as? Number)?.toDouble() ?: return null
            return if (at > 0 && at <= MAX_EXACT && at == Math.rint(at)) at.toLong() else null
        }

        private const val MAX_EXACT = 9_007_199_254_740_991.0
    }
}
