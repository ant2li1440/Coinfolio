package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.PerformanceSeries
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How many days the chart of the value history shows as two fingers stretch it (PinchZoom). Spread apart, they
 * leave fewer of the last days on it, down to [LEAST]; pinched together, more, up to the whole history: the days
 * change with the square of the fingers' distance ([SPEED]), so the fingers twice as far apart leave a quarter of
 * them. Where the days are those of a period offered (7 days, a month, …, all), that period is the one shown.
 *
 * The 24 hours are another chart, drawn from the prices of each hour: fingers spread on over [LEAST] days until
 * half of them would be left step to it, and fingers pinched together over it until it would be twice as long
 * step back to [LEAST] days.
 */
internal class ChartZoom {
    /**
     * What a pinch leaves on the chart: the [period] offered, or (null) the last [days] days when they are none
     * of the periods'. [tick]: a period offered was reached or passed on the way.
     */
    class Shown(val period: String?, val days: Int, val tick: Boolean)

    /** The days the fingers have asked for since they came down, not yet rounded; 0 between two pinches. */
    private var asked = 0.0

    /** What the fingers left on the chart at their last move: its period and days. */
    private var left: Pair<String, Int>? = null

    /** The fingers have lifted: the next ones start from the chart then on screen. */
    fun rest() {
        asked = 0.0
    }

    /**
     * The chart under the fingers: its [period], or the last [days] days when it shows none of the periods (else
     * 0), in a history of [whole] days whose periods counted in days are [spans].
     */
    private class Chart(val period: String, val days: Int, val spans: Map<String, Int>, val whole: Int) {
        /** The fewest days it can show: all there are, in a history shorter than [LEAST]. */
        val least = minOf(LEAST, whole)

        /** It is the chart of the 24 hours. */
        val hours = days == 0 && period == PerformanceSeries.H_DAY

        /** The days it shows; a period longer than the history shows all of it. */
        val shown = (if (days > 0) days else spans[period] ?: whole).coerceIn(least, whole)

        /** The period that is [count] days: the whole history when they are all of it; null for none. */
        fun named(count: Int): String? =
            if (count >= whole) PerformanceSeries.H_ALL else spans.entries.firstOrNull { it.value == count }?.key
    }

    /**
     * The fingers are [apart] times farther apart than a moment ago (below 1: closer) over the chart of [period],
     * or of the last [days] days when it shows none of the periods (else 0). [spans] says how many days each
     * period counted in days is, the whole history ([PerformanceSeries.H_ALL]) among them. Null when the chart
     * stays as it is.
     */
    fun pinch(apart: Float, period: String, days: Int, spans: Map<String, Int>): Shown? {
        val whole = spans[PerformanceSeries.H_ALL]
        if (whole == null || !(apart > 0f) || apart.isInfinite()) return null
        // Another chart than the one the fingers left (a period chosen meanwhile): they start from it.
        if (left != period to days) asked = 0.0
        val chart = Chart(period, days, spans, whole)
        val times = apart.toDouble().pow(SPEED)
        val shown = if (chart.hours) overHours(times, chart) else overDays(times, chart)
        left = if (shown == null) period to days else (shown.period ?: period) to shown.days
        return shown
    }

    /** Over the 24 hours: the fewest days again, once the fingers would have made it [FROM_HOURS] times as long. */
    private fun overHours(times: Double, chart: Chart): Shown? {
        if (asked <= 0.0) asked = 1.0
        asked = (asked / times).coerceIn(1.0, FROM_HOURS)
        if (asked < FROM_HOURS) return null
        asked = chart.least.toDouble()
        val shortest = chart.named(chart.least)
        return Shown(shortest, if (shortest == null) chart.least else 0, true)
    }

    /** Over a chart of days: [times] fewer of them, or the 24 hours past [TO_HOURS] of the fewest. */
    private fun overDays(times: Double, chart: Chart): Shown? {
        val before = chart.shown
        if (asked <= 0.0) asked = before.toDouble()
        val floor = chart.least * TO_HOURS
        asked = (asked / times).coerceIn(floor, chart.whole.toDouble())
        val count = asked.roundToInt().coerceIn(chart.least, chart.whole)
        return when {
            asked <= floor -> {
                asked = 1.0
                Shown(PerformanceSeries.H_DAY, 0, true)
            }
            count == before -> null
            else -> {
                val name = chart.named(count)
                // Reached or passed: a period's days are among those the chart went through, the last included.
                val through = if (count > before) before + 1..count else count until before
                Shown(name, if (name == null) count else 0, chart.spans.values.any { it in through })
            }
        }
    }

    private companion object {
        /** The fewest days a chart of days shows: those of the shortest period counted in days. */
        const val LEAST = 7

        /** The days change with this power of the fingers' distance. */
        const val SPEED = 2.0

        /** Over the fewest days, fingers spread on until this part of them would be left step to the 24 hours. */
        const val TO_HOURS = .5

        /** Over the 24 hours, fingers pinched until it would be this many times as long step back to days. */
        const val FROM_HOURS = 2.0
    }
}
