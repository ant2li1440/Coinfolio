package com.coinfolio.portfolio

import android.content.SharedPreferences
import android.os.SystemClock
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.SymbolCoin
import com.coinfolio.portfolio.data.TickerLogos
import com.coinfolio.portfolio.domain.AssetList
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Where the addresses of logos are asked: CoinGecko, or what a test answers in its place. */
interface LogoWeb {
    /** The addresses of the logos of the coins [ids], asked at once; a coin without one is left out. */
    @Throws(IOException::class)
    fun coins(ids: Collection<String>): Map<String, String>

    /** The coins listed under each of [tickers] (upper case), asked at once. */
    @Throws(IOException::class)
    fun tickers(tickers: Collection<String>): List<SymbolCoin>

    /** The address of the logo of the one coin [id], asked by itself; null when it has none. */
    @Throws(IOException::class)
    fun coin(id: String): String?

    /** The address of the logo of the one coin [id], asked anew whatever was answered before; null when it has none. */
    @Throws(IOException::class)
    fun anew(id: String): String? = coin(id)
}

/** CoinGecko itself. */
object LiveLogoWeb : LogoWeb {
    override fun coins(ids: Collection<String>): Map<String, String> {
        CoinGeckoClient.markets(ids)
        return ids.mapNotNull { id -> CoinGeckoClient.cachedLogoUrl(id)?.let { id to it } }.toMap()
    }

    override fun tickers(tickers: Collection<String>): List<SymbolCoin> = CoinGeckoClient.symbolCoins(tickers)

    override fun coin(id: String): String? = CoinGeckoClient.logoUrl(id)

    override fun anew(id: String): String? = CoinGeckoClient.refreshLogoUrl(id)
}

/**
 * The addresses of the logos, by what a sign shows: a coin's id, or the key of an asset an exchange holds that is no
 * coin the app knows («exchange:» and its ticker, [AssetList.TICKER_KEY]).
 *
 * A page shows many signs at once, and asking for each logo's address by itself ran into CoinGecko's limit of
 * requests: some coins got a logo and some did not. So the first sign that has no address waits a moment for the
 * others ([gather] ms) and asks for all that wait at once: one request for the coins and one for the tickers. Whose
 * logo a ticker gets, [TickerLogos.choose] says, by the price its exchange gives ([priced]).
 *
 * What is found is kept in [saved] for the next start. After a request fails, none is made for [QUIET_MILLIS]; a key
 * with no logo found is not asked about again while the app runs.
 */
class LogoAddresses(
    private val web: LogoWeb,
    private val saved: SharedPreferences,
    private val gather: Long = GATHER_MILLIS,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val waiting: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val prices = ConcurrentHashMap<String, Double>()

    @Volatile private var quietUntil = Long.MIN_VALUE

    /** A sign waits for the logo of [key]: its address is asked with the others'. */
    fun want(key: String) {
        waiting.add(key)
    }

    /** No sign waits for the logo of [key] any more. */
    fun done(key: String) {
        waiting.remove(key)
    }

    /** An exchange prices the asset of [key] at [price] USD (null: at nothing). */
    fun priced(key: String, price: Double?) {
        if (price != null && price.isFinite() && price > 0) prices[key] = price else prices.remove(key)
    }

    /** The address kept for [key]; null when none is. Asks nothing. */
    fun known(key: String): String? {
        val seeded = if (Portfolio.validCoinId(key)) CoinGeckoClient.cachedLogoUrl(key) else null
        val kept = seeded ?: try {
            saved.getString(key, null)
        } catch (ignored: ClassCastException) {
            null
        }
        return kept?.takeIf { CoinGeckoClient.validLogoUrl(it) }
    }

    /** [url] is where the logo of [key] is: kept for the next start too. */
    fun keep(key: String, url: String) {
        if (saved.all.size > KEPT_MOST) saved.edit().clear().apply()
        saved.edit().putString(key, url).apply()
    }

    /**
     * The address of the logo of [key], asked from CoinGecko when it is not kept: with all that wait, and, for a coin
     * that answer left out, once more by its exact id. Null when there is none, and while CoinGecko is not to be
     * asked. Blocks: for a worker thread.
     */
    fun of(key: String): String? {
        known(key)?.let { return it }
        val answered = synchronized(this) { known(key) != null || ask(key) }
        return known(key) ?: if (answered && Portfolio.validCoinId(key)) alone(key) else null
    }

    /**
     * Asks for all that wait and [key], unless [key] was asked about before (then there is nothing to wait for);
     * false when CoinGecko is not to be asked now, and when it did not answer.
     */
    private fun ask(key: String): Boolean = when {
        clock() < quietUntil -> false
        key in asked -> true
        !gathered() -> false
        else -> try {
            val keys = (waiting + key).filter { it !in asked && known(it) == null }
            askAbout(keys)
            asked.addAll(keys)
            true
        } catch (ignored: IOException) {
            quietUntil = clock() + QUIET_MILLIS
            false
        }
    }

    /** Waits for the other signs to ask; false when the wait was cut short (the loader is closing). */
    private fun gathered(): Boolean = try {
        if (gather > 0) Thread.sleep(gather)
        true
    } catch (ignored: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    /** One request for the coins among [keys] and one for the tickers; what is found is kept. */
    @Throws(IOException::class)
    private fun askAbout(keys: List<String>) {
        val ids = keys.filter { Portfolio.validCoinId(it) }
        if (ids.isNotEmpty()) web.coins(ids).filterKeys { it in ids }.forEach { (id, url) -> keep(id, url) }
        val tickers = keys.mapNotNull { tickerOf(it) }
        if (tickers.isEmpty()) return
        val found = TickerLogos.byTicker(web.tickers(tickers))
        for (ticker in tickers) {
            val asset = AssetList.TICKER_KEY + ticker
            TickerLogos.choose(prices[asset], found[ticker].orEmpty())?.let { keep(asset, it) }
        }
    }

    private fun alone(id: String): String? = try {
        web.coin(id)?.takeIf { CoinGeckoClient.validLogoUrl(it) }?.also { keep(id, it) }
    } catch (ignored: IOException) {
        quietUntil = clock() + QUIET_MILLIS
        null
    }

    companion object {
        /** How long the first sign waits for the others before asking (ms). */
        const val GATHER_MILLIS = 150L

        /** How long CoinGecko is left alone after a request for addresses failed (ms). */
        const val QUIET_MILLIS = 60_000L

        /** Past this many kept addresses the list is started anew. */
        private const val KEPT_MOST = 512

        /** The ticker of an asset's key, when CoinGecko can be asked about it; null for a coin's id. */
        @JvmStatic
        fun tickerOf(key: String): String? = key.takeIf { it.startsWith(AssetList.TICKER_KEY) }
            ?.substring(AssetList.TICKER_KEY.length)
            ?.takeIf { TickerLogos.askable(it) }

        /** Whether [key] can have a logo: a coin's id, or the key of a ticker that can be asked about. */
        @JvmStatic
        fun loadable(key: String?): Boolean = key != null && (Portfolio.validCoinId(key) || tickerOf(key) != null)

        /** The name of the file the logo of [key] is kept in: no coin's id begins with «~». */
        @JvmStatic
        fun fileOf(key: String): String = (tickerOf(key)?.let { "~$it" } ?: key) + ".img"
    }
}
