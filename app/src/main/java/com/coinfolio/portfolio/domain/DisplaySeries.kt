package com.coinfolio.portfolio.domain

import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The value history as the display currency counts it: each record at the rate of its day (DisplayLedger), and each
 * past day's close at the rate of that day, so that a day of the chart is worth in that currency what it was worth on
 * that day. Like DisplayLedger, the amounts stay in dollars at today's rate: the chart shows them with the one current
 * rate as before, and PerformanceSeries counts them unchanged. The closes of today, the hourly closes of the last
 * 24 hours and the live quotes stay at today's rate. In dollars, or without today's rate, the series is the one in
 * dollars.
 */
object DisplaySeries {
    private const val USD = "USD"

    /** PerformanceSeries.build of the records and closes as [display] counts them; the other inputs as they are. */
    @JvmStatic
    @Suppress("LongParameterList") // PerformanceSeries.build's own inputs, and the display currency
    fun build(
        purchases: List<Portfolio.Purchase>,
        operations: List<Portfolio.BalanceOperation>,
        daily: Map<String, Map<String, Double>>?,
        hourly: Map<String, Map<Long, Double>>?,
        live: Map<String, Double>?,
        quoteTime: Long,
        now: Long,
        coin: String?,
        display: DisplayLedger.Display,
    ): PerformanceSeries {
        val ledger = DisplayLedger.of(purchases, operations, display)
        return PerformanceSeries.build(
            ledger.purchases, ledger.operations, closes(daily, display), hourly, live, quoteTime, now, coin,
        )
    }

    /**
     * WatchSeries.build of [coin], which the portfolio has no records of: its prices alone, the closes as [display]
     * counts them; the other inputs as they are.
     */
    @JvmStatic
    @Suppress("LongParameterList") // PerformanceSeries.build's own inputs, less the records, and the display currency
    fun watch(
        daily: Map<String, Map<String, Double>>?,
        hourly: Map<String, Map<Long, Double>>?,
        live: Map<String, Double>?,
        quoteTime: Long,
        now: Long,
        coin: String,
        display: DisplayLedger.Display,
    ): PerformanceSeries =
        WatchSeries.build(closes(daily, display)?.get(coin), hourly?.get(coin), live?.get(coin), quoteTime, now, coin)

    /**
     * The daily closes ([daily]: coin -> ISO date -> dollars) as [display] counts them: a past day's close at the rate
     * of that day, in dollars at today's rate. A close of today or later, of a day whose rate is not known, or of a
     * date that cannot be read stays as it is. In dollars, or without today's rate, [daily] itself.
     */
    @JvmStatic
    fun closes(
        daily: Map<String, Map<String, Double>>?,
        display: DisplayLedger.Display,
    ): Map<String, Map<String, Double>>? {
        val now = display.now?.takeIf { it.isFinite() && it > 0 }
        if (daily == null || display.code == USD || now == null) return daily
        val factors = HashMap<String, Double>()
        return daily.mapValues { (_, closes) ->
            closes.mapValues { (date, close) -> close * factors.getOrPut(date) { factor(date, display, now) } }
        }
    }

    /** Dollars at today's rate ([now]) for one dollar of [date]; 1 when that day's rate is not to be had. */
    private fun factor(date: String, display: DisplayLedger.Display, now: Double): Double {
        val day = try {
            LocalDate.parse(date)
        } catch (ignored: DateTimeParseException) {
            null
        }
        val rate = day?.takeIf { it.isBefore(display.today) }?.let { display.days.on(it) }
            ?.takeIf { it.isFinite() && it > 0 }
        return if (rate == null) 1.0 else rate / now
    }
}
