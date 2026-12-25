package com.coinfolio.portfolio.domain

import java.time.LocalDate
import java.time.YearMonth

/**
 * What a calendar month ([month] of [year], January is 1) added to the result of the portfolio, or took from it
 * ([profit]). [approximate] when the result at the end of the month, or of the one before, was not all known: a coin
 * held had no price then, so what it did is counted in another month.
 */
data class MonthProfit(
    @JvmField val year: Int,
    @JvmField val month: Int,
    @JvmField val profit: Double,
    @JvmField val approximate: Boolean,
)

/**
 * «Прибыль по месяцам»: the result of the portfolio (value less what was put in, plus what the sales made:
 * PerformanceSeries.Point.profit) taken apart by calendar months, in UTC as the history's days are.
 */
object MonthlyProfit {
    /**
     * The months of [frame], a frame of days (the portfolio's whole history), from its first month to its last, each
     * with what the result was at the month's last point less what it was at the last point of the month before
     * (nothing before the first point). New money is not a result, so a purchase adds nothing by itself. Summed, the
     * months are the result at the frame's last point that could be valued. A point that could not be valued (no
     * coin held had a price) leaves the result as it was, and its month approximate.
     */
    @JvmStatic fun of(frame: PerformanceSeries.Frame?): List<MonthProfit> {
        if (frame == null || frame.hourly || frame.prices) return emptyList()
        val months = ArrayList<MonthProfit>()
        var month: YearMonth? = null
        var before = Close(0.0, false)
        var last = before
        for (point in frame.points) {
            // A day's close is a millisecond before the next day; the live point is of the day it is taken on.
            val key = YearMonth.from(LocalDate.ofEpochDay(Math.floorDiv(point.at, DAY_MS)))
            if (month != null && key != month) {
                months += added(month, before, last)
                before = last
            }
            month = key
            val profit = point.profit()
            last = if (profit == null) Close(last.profit, true) else Close(profit, point.excluded.isNotEmpty())
        }
        if (month != null) months += added(month, before, last)
        return months
    }

    /** The result at a point, and whether a coin held was left out of it for want of a price. */
    private class Close(val profit: Double, val partial: Boolean)

    private fun added(month: YearMonth, before: Close, last: Close) =
        MonthProfit(month.year, month.monthValue, last.profit - before.profit, before.partial || last.partial)

    private const val DAY_MS = PerformanceSeries.DAY_MS
}
