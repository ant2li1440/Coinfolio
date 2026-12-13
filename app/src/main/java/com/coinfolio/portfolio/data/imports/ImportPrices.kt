package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.BinanceHistoryClient
import com.coinfolio.portfolio.data.CoinbaseHistoricalPriceClient
import com.coinfolio.portfolio.data.FrankfurterRates
import com.coinfolio.portfolio.data.FxDays
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.HistoricalPriceClient
import com.coinfolio.portfolio.data.HistoricalPriceClient.Cancellation
import java.io.IOException
import java.io.InterruptedIOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.SortedSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** USD closes of a coin by day (ISO), [from] to [through] included, as far as a source has them. Blocks. */
fun interface CoinCloses {
    @Throws(IOException::class)
    fun daily(id: String, from: LocalDate, through: LocalDate): Map<String, Double>
}

/** The USD prices found for a file's trades, and the last reason a source gave for a coin or currency still short. */
class FoundPrices(private val prices: Map<Pair<Leg, String>, Double>, val problems: Map<Leg, String>) : DayPrices {
    override fun usd(leg: Leg, date: String): Double? = prices[leg to date]
}

/**
 * Finds the USD prices that a file's trades need ([TradeImport.pricesNeeded]) before they are made into records:
 * - of a currency: one over its rate of the day from [currencies] (units of it for one dollar), asked for once for all
 *   its days; a day without a published rate takes the last one within a week, as the display currency does;
 * - of a coin: its close of the day, asked of [coins] in turn: a day one source does not have is asked of the next,
 *   and a source that fails is passed over for that coin. Only a finished UTC day has a close: a trade made today has
 *   no price yet. A coin's days are asked for in pages of at most [PAGE_DAYS] around the days needed.
 *
 * Nothing is kept: the rates and closes are asked for each time and are only used for the records being made.
 */
class ImportPrices(
    private val currencies: FxHistory.Source,
    private val coins: (Cancellation) -> List<CoinCloses>,
    private val today: () -> LocalDate = { LocalDate.now(ZoneOffset.UTC) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** The prices of [needed], found off the main thread; cancelling the caller stops the asking. */
    suspend fun find(needed: Set<Pair<Leg, String>>): FoundPrices =
        runInterruptible(io) { find(needed, Cancellation()) }

    /** The prices of [needed]; blocks. [cancel] stops the asking between requests. */
    @Throws(InterruptedIOException::class)
    fun find(needed: Set<Pair<Leg, String>>, cancel: Cancellation): FoundPrices {
        val search = Search(cancel, today())
        for ((leg, days) in needed.groupBy({ it.first }, { LocalDate.parse(it.second) })) {
            cancel.check()
            when (leg) {
                is Leg.Money -> search.currency(leg, days)
                is Leg.Coin -> search.coin(leg, days)
                Leg.Usd -> Unit
            }
        }
        return FoundPrices(search.prices, search.problems)
    }

    private inner class Search(private val cancel: Cancellation, private val now: LocalDate) {
        val prices = HashMap<Pair<Leg, String>, Double>()
        val problems = LinkedHashMap<Leg, String>()
        private val sources by lazy { coins(cancel) }

        fun currency(leg: Leg.Money, days: List<LocalDate>) {
            val rates = try {
                FxDays(leg.code, currencies.daily(leg.code, days.min().minusDays(FxDays.CARRY_DAYS), now), 0)
            } catch (stop: InterruptedIOException) {
                throw stop
            } catch (failure: IOException) {
                problems[leg] = failure.message.orEmpty()
                return
            }
            for (day in days) rates.on(day)?.takeIf(::usable)?.let { prices[leg to day.toString()] = 1 / it }
        }

        fun coin(leg: Leg.Coin, days: List<LocalDate>) {
            val missing = days.filter { it < now }.toSortedSet()
            for (source in sources) {
                if (missing.isEmpty()) break
                ask(source, leg, missing)
                missing.removeAll { (leg to it.toString()) in prices }
            }
            if (missing.isEmpty()) problems.remove(leg)
        }

        /** Asks [source] for the closes of [leg] on [missing] days, page by page, until it fails. */
        private fun ask(source: CoinCloses, leg: Leg.Coin, missing: SortedSet<LocalDate>) {
            for ((from, through) in pages(missing)) {
                cancel.check()
                val closes = try {
                    source.daily(leg.id, from, through)
                } catch (stop: InterruptedIOException) {
                    throw stop
                } catch (failure: IOException) {
                    problems[leg] = failure.message.orEmpty()
                    return
                }
                for (day in missing) {
                    closes[day.toString()]?.takeIf(::usable)?.let { prices[leg to day.toString()] = it }
                }
            }
        }
    }

    companion object {
        /** The longest page the app asks Coinbase for (CoinbaseHistoricalPriceClient); the other sources take it. */
        const val PAGE_DAYS = 299L

        /** Prices from the network: currencies from Frankfurter; coins from Coinbase, then Binance, then CoinGecko. */
        @JvmStatic fun live(): ImportPrices = ImportPrices(FxHistory.Source(FrankfurterRates::daily), ::liveCoins)

        /** The coin sources of [live]: the two with years of daily closes first; CoinGecko's free ones reach a year. */
        @JvmStatic fun liveCoins(cancel: Cancellation): List<CoinCloses> {
            val coinbase = CoinbaseHistoricalPriceClient.HistorySession(cancel)
            return listOf(
                CoinCloses { id, from, through -> coinbase.daily(id, from, through) },
                CoinCloses { id, from, through -> BinanceHistoryClient.daily(id, from, through, cancel) },
                CoinCloses { id, from, through -> HistoricalPriceClient.fetchDailyPage(id, from, through, cancel) },
            )
        }

        /**
         * [days] in runs of at most [PAGE_DAYS], each from a day needed to the last day needed within the run: the
         * days between two days needed far apart are not asked for.
         */
        @JvmStatic fun pages(days: SortedSet<LocalDate>): List<Pair<LocalDate, LocalDate>> {
            val pages = mutableListOf<Pair<LocalDate, LocalDate>>()
            for (day in days) {
                val last = pages.lastOrNull()
                if (last != null && day < last.first.plusDays(PAGE_DAYS)) {
                    pages[pages.lastIndex] = last.first to day
                } else {
                    pages += day to day
                }
            }
            return pages
        }

        private fun usable(price: Double): Boolean = price.isFinite() && price > 0
    }
}
