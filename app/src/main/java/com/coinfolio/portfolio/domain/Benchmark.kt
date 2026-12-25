package com.coinfolio.portfolio.domain

import java.time.LocalDate

/**
 * What the portfolio's money would have come to in one coin alone ([coin]): every purchase buys that coin for the same
 * money on the same day, and every sale sells it for the same money on its day, or all there is of it when that is
 * worth less. [paid] is the money of the purchases, [taken] what the sales of the coin brought, [value] what is left
 * of it is worth now. [estimated]: a price was carried from an earlier day, or the price now is not a fresh quote.
 */
class Benchmark(
    @JvmField val coin: String,
    @JvmField val value: Double,
    @JvmField val paid: Double,
    @JvmField val taken: Double,
    @JvmField val estimated: Boolean,
) {
    /**
     * The result, counted as the portfolio's own is (PortfolioAnalytics): what is held is worth and what the sales
     * brought, less what the purchases cost.
     */
    val result: Double get() = value + taken - paid
}

/** The coins the portfolio is compared with (Benchmark), and what they would have come to. */
object Benchmarks {
    const val BITCOIN = "bitcoin"
    const val ETHEREUM = "ethereum"

    @JvmField val COINS: List<String> = listOf(BITCOIN, ETHEREUM)

    /**
     * The coins compared with are asked for from the first day anything was recorded: [starts] (coin -> the first
     * second of its history) gets them from its earliest second on. With nothing recorded nothing is added.
     */
    @JvmStatic fun addTo(starts: MutableMap<String, Long>) {
        val first = starts.values.minOrNull() ?: return
        for (coin in COINS) starts.merge(coin, first) { own, asked -> minOf(own, asked) }
    }

    /**
     * Each coin of [COINS] the records can be compared with, as the display currency counts the records and the closes
     * (DisplayLedger, DisplaySeries): the inputs are DisplaySeries.build's, so the results stand beside the
     * portfolio's own. A coin without a price for a day money moved on, or without a price now, is left out.
     */
    @JvmStatic
    @Suppress("LongParameterList") // DisplaySeries.build's own inputs, less the coin
    fun of(
        purchases: List<Portfolio.Purchase>,
        operations: List<Portfolio.BalanceOperation>,
        daily: Map<String, Map<String, Double>>?,
        hourly: Map<String, Map<Long, Double>>?,
        live: Map<String, Double>?,
        quoteTime: Long,
        now: Long,
        display: DisplayLedger.Display,
    ): List<Benchmark> {
        val ledger = DisplayLedger.of(purchases, operations, display)
        val today = LocalDate.ofEpochDay(Math.floorDiv(now, PerformanceSeries.DAY_MS))
        return COINS.mapNotNull { coin ->
            val closes = DisplaySeries.closes(daily?.get(coin)?.let { mapOf(coin to it) }, display)?.get(coin)
            val current = MarketQuotes.nowQuote(live?.get(coin), quoteTime, now, hourly?.get(coin), closes)
            current?.let { Replay(coin, closes, it, today).of(ledger.purchases, ledger.operations) }
        }
    }

    /**
     * [coin] alone in place of the records: [closes] (ISO date -> its close) price the money of the days before
     * [today], [current] the money of today and what is left.
     */
    @JvmStatic
    @Suppress("LongParameterList") // the records, the coin, its prices and the day: what the comparison is of
    fun of(
        coin: String,
        purchases: List<Portfolio.Purchase>,
        operations: List<Portfolio.BalanceOperation>,
        closes: Map<String, Double>?,
        current: Double,
        today: LocalDate,
    ): Benchmark? = Replay(coin, closes, MarketQuotes.Quote(current, false), today).of(purchases, operations)

    /** Money put in ([money] above zero) or taken out (below) on [date]. */
    private class Flow(val date: String, val money: Double)

    private class Replay(
        val coin: String,
        val closes: Map<String, Double>?,
        val current: MarketQuotes.Quote,
        val today: LocalDate,
    ) {
        private var units = 0.0
        private var paid = 0.0
        private var taken = 0.0
        private var estimated = current.estimated

        /** Null without a purchase to compare, or without the coin's price for a day money moved on. */
        fun of(purchases: List<Portfolio.Purchase>, operations: List<Portfolio.BalanceOperation>): Benchmark? {
            val last = today.toString()
            // As the ledger is replayed (LedgerReplay): in date order, a day's purchases before its sales.
            val flows = (purchases.map { Flow(it.date, it.invested) } +
                operations.filter { it.isSale }.map { Flow(it.date, -it.proceeds) })
                .filter { it.date <= last && it.money.isFinite() && it.money != 0.0 }
                .sortedWith(compareBy<Flow> { it.date }.thenBy { it.money < 0 })
            val priced = flows.all(::apply)
            return if (!priced || paid <= 0) null else Benchmark(coin, units * current.price, paid, taken, estimated)
        }

        /** False when the coin has no price for the day of [flow]. */
        private fun apply(flow: Flow): Boolean {
            val day = LocalDate.parse(flow.date)
            val quote = if (day == today) current else MarketQuotes.dailyQuote(closes, day)
            if (quote == null) return false
            estimated = estimated || quote.estimated
            if (flow.money > 0) {
                units += flow.money / quote.price
                paid += flow.money
            } else {
                // No more can be sold than there is: the rest of that money the coin alone would not have brought.
                val sold = minOf(units, -flow.money / quote.price)
                units -= sold
                taken += sold * quote.price
            }
            return true
        }
    }
}
