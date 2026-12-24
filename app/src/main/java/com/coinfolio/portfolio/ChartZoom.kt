package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.PerformanceSeries
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Which days the chart of the value history shows as two fingers stretch it (PinchZoom). Spread apart, they leave
 * fewer days on it, down to [LEAST]; pinched together, more, up to the whole history: the days change with the
 * square of the fingers' distance ([SPEED]), so the fingers twice as far apart leave a quarter of them.
 *
 * The chart stretches around the fingers: the day under their middle stays under it, so fingers spread over the
 * past leave the past on the chart, which then ends before today. Near an end of the chart (its last [EDGE] or its
 * first) that end is what stays: fingers at the right keep today where it is. Fingers moved sideways together slide
 * the days along with them, as far as the history goes; an end held at the end of the history does not slide.
 *
 * Where the days are those of a period offered (7 days, a month, …, all) and end today, that period is the one
 * shown.
 *
 * The 24 hours are another chart, drawn from the prices of each hour: fingers spread on over the last [LEAST] days
 * until half of them would be left step to it, and fingers pinched together over it until it would be twice as long
 * step back to the last [LEAST] days. Days that end before today do not step to it.
 */
internal class ChartZoom {
    /**
     * What a pinch leaves on the chart: the [period] offered, or (null) [days] days when they are none of the
     * periods', which end [back] days before today (0: today). [tick]: a period offered was reached or passed on
     * the way.
     */
    class Shown(val period: String?, val days: Int, val back: Int, val tick: Boolean)

    /**
     * The chart under the fingers: its [period], or [days] days when it shows none of the periods (else 0), which
     * end [back] days before today.
     */
    data class Over(val period: String, val days: Int, val back: Int)

    /** The days the fingers have asked for since they came down, not yet rounded; 0 between two pinches. */
    private var asked = 0.0

    /** How many days before today the days asked for end, not yet rounded. */
    private var gone = 0.0

    /** What the fingers left on the chart at their last move. */
    private var left: Over? = null

    /** The fingers have lifted: the next ones start from the chart then on screen. */
    fun rest() {
        asked = 0.0
    }

    /** The chart [over] which the fingers are, in a history of [whole] days whose periods in days are [spans]. */
    private class Chart(over: Over, val spans: Map<String, Int>, val whole: Int) {
        /** The fewest days it can show: all there are, in a history shorter than [LEAST]. */
        val least = minOf(LEAST, whole)

        /** It is the chart of the 24 hours. */
        val hours = over.days == 0 && over.period == PerformanceSeries.H_DAY

        /** The days it shows; a period longer than the history shows all of it. */
        val shown = (if (over.days > 0) over.days else spans[over.period] ?: whole).coerceIn(least, whole)

        /** How many days before today it ends: none for a period, and never so many that it starts before all. */
        val back = (if (over.days > 0) over.back else 0).coerceIn(0, whole - shown)

        /** The period that is [count] days: the whole history when they are all of it; null for none. */
        fun named(count: Int): String? =
            if (count >= whole) PerformanceSeries.H_ALL else spans.entries.firstOrNull { it.value == count }?.key

        /**
         * What the fingers leave where this chart was: about [count] days that end about [gone] days before today,
         * as many and as far back as the history has. Null when those are the days it shows.
         */
        fun left(count: Int, gone: Int): Shown? {
            val days = count.coerceIn(least, whole)
            val ends = gone.coerceIn(0, whole - days)
            if (days == shown && ends == back) return null
            val name = if (ends == 0) named(days) else null
            // Reached or passed: a period's days are among those the chart went through, the last included; or
            // days of the past have come to end today, and are a period's.
            val through = if (days > shown) shown + 1..days else days until shown
            val reached = spans.values.any { it in through } || back > 0 && name != null
            return if (name == null) Shown(null, days, ends, ends == 0 && reached) else Shown(name, 0, 0, reached)
        }
    }

    /**
     * How far along the chart the fingers' middle was a move ago ([from]) and is now ([at]): 0 at its first day, 1
     * at its last.
     */
    private class Move(val from: Float, val at: Float) {
        /** The place of the chart that stays where it is as it stretches: an end near the fingers, else theirs. */
        val hold = if (at >= 1 - EDGE) 1.0 else if (at <= EDGE) 0.0 else at.toDouble()

        /**
         * How many days before today the chart ends once it shows [next] days where it showed [size] and ended
         * [gone] days before today; [most] is as far back as the history lets it end.
         */
        fun ends(gone: Double, size: Double, next: Double, most: Double): Double {
            val day = gone + (1 - hold) * (size - 1)
            val stretched = (day - (1 - hold) * (next - 1)).coerceIn(0.0, most)
            // An end held where the history ends stays there: the fingers stretch the chart, they do not slide it.
            return when {
                hold == 1.0 && stretched < AT_END -> 0.0
                hold == 0.0 && stretched > most - AT_END -> most
                else -> (stretched + (at - from) * (next - 1)).coerceIn(0.0, most)
            }
        }
    }

    /**
     * The fingers are [apart] times farther apart than a moment ago (below 1: closer), and their middle, which was
     * [from] this far along the chart [over] which they are then, is [at] this far along it now (0 at its first
     * day, 1 at its last). [spans] says how many days each period counted in days is, the whole history
     * ([PerformanceSeries.H_ALL]) among them. Null when the chart stays as it is.
     */
    fun pinch(apart: Float, from: Float, at: Float, over: Over, spans: Map<String, Int>): Shown? {
        val whole = spans[PerformanceSeries.H_ALL]
        if (whole == null || !somewhere(apart, from, at)) return null
        // Another chart than the one the fingers left (a period chosen meanwhile): they start from it.
        if (left != over) asked = 0.0
        val chart = Chart(over, spans, whole)
        val times = apart.toDouble().pow(SPEED)
        val move = Move(from.coerceIn(0f, 1f), at.coerceIn(0f, 1f))
        val shown = if (chart.hours) overHours(times, chart) else overDays(times, move, chart)
        left = if (shown == null) over else Over(shown.period ?: over.period, shown.days, shown.back)
        return shown
    }

    /** The fingers are somewhere: [apart] by some distance, their middle at places along the chart. */
    private fun somewhere(apart: Float, from: Float, at: Float) =
        apart > 0f && apart.isFinite() && from.isFinite() && at.isFinite()

    /** Over the 24 hours: the fewest days again, once the fingers would have made it [FROM_HOURS] times as long. */
    private fun overHours(times: Double, chart: Chart): Shown? {
        if (asked <= 0.0) asked = 1.0
        asked = (asked / times).coerceIn(1.0, FROM_HOURS)
        if (asked < FROM_HOURS) return null
        asked = chart.least.toDouble()
        gone = 0.0
        val shortest = chart.named(chart.least)
        return Shown(shortest, if (shortest == null) chart.least else 0, 0, true)
    }

    /**
     * Over a chart of days: [times] fewer of them around where the fingers are ([move]), or the 24 hours past
     * [TO_HOURS] of the fewest when the days end today.
     */
    private fun overDays(times: Double, move: Move, chart: Chart): Shown? {
        if (asked <= 0.0) {
            asked = chart.shown.toDouble()
            gone = chart.back.toDouble()
        }
        val least = chart.least.toDouble()
        val whole = chart.whole.toDouble()
        val today = chart.back == 0
        val floor = if (today) least * TO_HOURS else least
        val size = asked.coerceIn(least, whole)
        asked = (asked / times).coerceIn(floor, whole)
        if (today && asked <= floor) {
            asked = 1.0
            gone = 0.0
            return Shown(PerformanceSeries.H_DAY, 0, 0, true)
        }
        val next = asked.coerceIn(least, whole)
        gone = move.ends(gone, size, next, whole - next)
        return chart.left(asked.roundToInt(), gone.roundToInt())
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

        /** Fingers whose middle is in this part of the chart from an end hold that end where it is. */
        const val EDGE = .2f

        /** A chart that ends (or starts) within this part of a day of where the history does is at its end. */
        const val AT_END = .5
    }
}
