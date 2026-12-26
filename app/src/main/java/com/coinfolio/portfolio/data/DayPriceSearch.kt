package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.CoinCloses
import com.coinfolio.portfolio.data.imports.ImportPrices
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** USD for one coin at the close of [day] (UTC). */
class DayPrice(@JvmField val usd: Double, @JvmField val day: LocalDate)

/** Finds a coin's price of a day ([DayPrices.on]); blocks and may throw [IOException]. Tests use fakes. */
fun interface DayPriceFinder {
    @Throws(IOException::class)
    fun on(coin: String, day: LocalDate): DayPrice
}

/** The price the swap form fills in for the coin received on the day of the swap, looked up off the main thread. */
class DayPriceSearch(
    private val finder: DayPriceFinder = DayPriceFinder { coin, day -> DayPrices.on(coin, day) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** USD for one [coin] (its CoinGecko id) on [day]. */
    suspend fun price(coin: String, day: LocalDate): DayPrice = withContext(io) { finder.on(coin, day) }

    /** [done] gets the price, or null when no source has one, on [scope]'s thread; nothing once it is cancelled. */
    fun priceIn(scope: CoroutineScope, coin: String, day: LocalDate, done: Consumer<DayPrice?>): Job = scope.launch {
        val price = try {
            price(coin, day)
        } catch (ignored: IOException) {
            null
        }
        done.accept(price)
    }
}

/**
 * A coin's USD price of a day from the sources a file's import asks ([ImportPrices.liveCoins]: Coinbase, then Binance,
 * then CoinGecko, whose free history reaches a year back): the day's close, of the first source that has one.
 */
object DayPrices {
    /** The price of [coin] (its CoinGecko id) on [day]. Blocks: call it off the UI thread. */
    @Throws(IOException::class)
    fun on(coin: String, day: LocalDate): DayPrice {
        val sources = ImportPrices.liveCoins(HistoricalPriceClient.Cancellation())
        return on(coin, day, LocalDate.now(ZoneOffset.UTC), sources)
    }

    /**
     * The close of [coin] on [day] when it is [today] in UTC, asked of [sources] in turn: one that fails or has no
     * close of that day is passed over. Only a finished day has a close, so today, or a later day, as a swap made
     * this morning east of UTC can be, gets yesterday's: the latest there is.
     */
    @Throws(IOException::class)
    fun on(coin: String, day: LocalDate, today: LocalDate, sources: List<CoinCloses>): DayPrice {
        val asked = minOf(day, today.minusDays(1))
        for (source in sources) {
            val close = try {
                source.daily(coin, asked, asked)[asked.toString()]
            } catch (ignored: IOException) {
                null
            }
            if (close != null && close.isFinite() && close > 0) return DayPrice(close, asked)
        }
        throw IOException("No close of $coin on $asked")
    }
}
