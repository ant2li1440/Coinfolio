package com.coinfolio.portfolio.ui.analytics

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The months the bars of «Прибыль по месяцам» show: [count] of them, which end [back] months before the latest of
 * the history (0: with it).
 */
data class MonthsWindow(val count: Int, val back: Int) {
    /** These months in a history of [whole]: as many as it has, no fewer than [LEAST], and no farther back. */
    fun within(whole: Int): MonthsWindow {
        val shown = count.coerceIn(minOf(LEAST, whole), maxOf(whole, 1))
        return MonthsWindow(shown, back.coerceIn(0, maxOf(whole - shown, 0)))
    }

    /**
     * A step from these months of a history of [whole] to [more] of them, or to fewer: to the next number of
     * months that is a mark ([marks]). Null when there is none: all are shown, or the fewest.
     */
    fun stepped(whole: Int, more: Boolean): MonthsWindow? {
        val shown = within(whole)
        val marks = marks(whole)
        val next = if (more) marks.firstOrNull { it > shown.count } else marks.lastOrNull { it < shown.count }
        return next?.let { MonthsWindow(it, shown.back).within(whole) }
    }

    companion object {
        /** The fewest months the bars show, in a history that has as many. */
        const val LEAST = 3
        const val YEAR = 12
        const val HALF_YEAR = 6

        /** The months shown until two fingers say otherwise: the last year. */
        @JvmField val LAST_YEAR = MonthsWindow(YEAR, 0)

        /**
         * The numbers of months felt as two fingers pass them, in a history of [whole]: the fewest, every half a
         * year, and all there are.
         */
        fun marks(whole: Int): List<Int> {
            val least = minOf(LEAST, whole)
            return (listOf(least, whole) + (HALF_YEAR..whole step HALF_YEAR)).filter { it >= least }.distinct().sorted()
        }

        /** Whether the bars, which showed [before] months and show [after], reached or passed a mark on the way. */
        fun marked(before: Int, after: Int, whole: Int): Boolean {
            val through = if (after > before) before + 1..after else after until before
            return marks(whole).any { it in through }
        }

        /**
         * Of [count] bars, every which month has its name under its bar: each one up to a year of them, then the
         * first of each quarter, of each half a year, of each year, so the names have room.
         */
        fun labelStep(count: Int): Int = when {
            count <= YEAR -> 1
            count <= YEAR * QUARTERS_YEARS -> YEAR / QUARTERS
            count <= YEAR * HALVES_YEARS -> HALF_YEAR
            else -> YEAR
        }

        /** Whether [month] (January is 1) has its name under its bar when every [step]th has. */
        fun labelled(month: Int, step: Int) = (month - 1) % step == 0

        /**
         * The bars of [months] (each the number of its month, January is 1) taken in runs, each from a month whose
         * name is under its bar to the next such: how many bars each run has. The first run starts at the first
         * bar, whether it has a name or not.
         */
        fun labelRuns(months: List<Int>, step: Int): List<Int> {
            val starts = months.indices.filter { it == 0 || labelled(months[it], step) }
            return starts.mapIndexed { index, start -> (starts.getOrNull(index + 1) ?: months.size) - start }
        }

        private const val QUARTERS = 4
        private const val QUARTERS_YEARS = 3
        private const val HALVES_YEARS = 6
    }
}

/**
 * Which months the bars show as two fingers stretch them (PinchZoom), as the chart of the history is stretched
 * (ChartZoom). Spread apart, they leave fewer months, down to [MonthsWindow.LEAST]; pinched together, more, up to
 * the whole history: the months change with the square of the fingers' distance ([SPEED]).
 *
 * The bars stretch around the fingers: the month under their middle stays under it, so fingers spread over earlier
 * months leave those, and the bars then end before the latest month. Near an end of the bars (their last [EDGE] or
 * their first) that end is what stays. Fingers moved sideways together slide the months along with them, as far as
 * the history goes.
 */
internal class MonthsZoom {
    /** What a pinch leaves on the bars: the months of [window]; [tick]: a mark was reached or passed on the way. */
    class Left(val window: MonthsWindow, val tick: Boolean)

    /** The months the fingers have asked for since they came down, not yet rounded; 0 between two pinches. */
    private var asked = 0.0

    /** How many months before the latest the months asked for end, not yet rounded. */
    private var gone = 0.0

    /** What the fingers left on the bars at their last move. */
    private var left: MonthsWindow? = null

    /** The fingers have lifted: the next ones start from the bars then on screen. */
    fun rest() {
        asked = 0.0
    }

    /**
     * The fingers are [apart] times farther apart than a moment ago (below 1: closer), and their middle, which was
     * [from] this far along the bars then, is [at] this far along them now (0 at the left of the first bar, 1 at
     * the right of the last). The bars show the months [over] of a history of [whole]. Null when they stay as they
     * are.
     */
    fun pinch(apart: Float, from: Float, at: Float, over: MonthsWindow, whole: Int): Left? {
        if (whole <= 0 || !somewhere(apart, from, at)) return null
        val shown = over.within(whole)
        // Other bars than the fingers left (a step made meanwhile), or new fingers: they start from these.
        if (asked <= 0.0 || left != shown) {
            asked = shown.count.toDouble()
            gone = shown.back.toDouble()
        }
        val size = asked
        val least = minOf(MonthsWindow.LEAST, whole).toDouble()
        asked = (asked / apart.toDouble().pow(SPEED)).coerceIn(least, whole.toDouble())
        gone = ends(from.coerceIn(0f, 1f), at.coerceIn(0f, 1f), size, whole - asked)
        val next = MonthsWindow(asked.roundToInt(), gone.roundToInt()).within(whole)
        left = next
        return if (next == shown) null else Left(next, MonthsWindow.marked(shown.count, next.count, whole))
    }

    /** The fingers are somewhere: [apart] by some distance, their middle at places along the bars. */
    private fun somewhere(apart: Float, from: Float, at: Float) =
        apart > 0f && apart.isFinite() && from.isFinite() && at.isFinite()

    /**
     * How many months before the latest the bars end once they show [asked] months where they showed [size] and
     * ended [gone] before it, the fingers' middle having moved [from] one place along them to another ([at]);
     * [most] is as far back as the history lets them end.
     */
    private fun ends(from: Float, at: Float, size: Double, most: Double): Double {
        // The place that stays where it is as the bars stretch: an end near the fingers, else theirs.
        val hold = if (at >= 1 - EDGE) 1.0 else if (at <= EDGE) 0.0 else at.toDouble()
        val month = gone + (1 - hold) * size
        val stretched = (month - (1 - hold) * asked).coerceIn(0.0, most)
        // An end held where the history ends stays there: the fingers stretch the bars, they do not slide them.
        return when {
            hold == 1.0 && stretched < AT_END -> 0.0
            hold == 0.0 && stretched > most - AT_END -> most
            else -> (stretched + (at - from) * asked).coerceIn(0.0, most)
        }
    }

    private companion object {
        /** The months change with this power of the fingers' distance. */
        const val SPEED = 2.0

        /** Fingers whose middle is in this part of the bars from an end hold that end where it is. */
        const val EDGE = .2f

        /** Bars that end (or start) within this part of a month of where the history does are at its end. */
        const val AT_END = .5
    }
}
