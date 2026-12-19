package com.coinfolio.portfolio

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** From the first to the second. */
private typealias Range = Pair<Double, Double>

/**
 * The value axis of a chart: from [low] at the plot's bottom to [high] at its top, marked at every multiple of
 * [step] between them. Made by [of] to fit the values drawn with room to spare, so that a line never runs along the
 * plot's top or bottom edge (a fall of 80% reads on an axis down to -100%, not along a bottom edge at -80%), a few
 * cents of change never fill the whole plot, and the axis is marked at round numbers, about four steps apart. An end
 * of the axis is a mark only when one is near: a fall from just above zero leaves no empty step over zero.
 */
internal class ChartScale private constructor(val low: Double, val high: Double, val step: Double) {

    /** How many steps there are between the first mark and the last. */
    private fun steps(): Int = marks().size - 1

    /** The values the axis is marked at: every multiple of [step] from [low] to [high]. */
    fun marks(): DoubleArray {
        val first = ceil(low / step - ROUNDING).toLong()
        val last = floor(high / step + ROUNDING).toLong()
        return DoubleArray((last - first + 1).toInt().coerceAtLeast(0)) { (first + it) * step }
    }

    companion object {
        /** How many steps an axis is best split into; the fewest and the most it may be. */
        private const val STEPS = 4
        private const val FEWEST_STEPS = 3
        private const val MOST_STEPS = 6

        /** Round steps: these times a power of ten. */
        private val ROUND = doubleArrayOf(1.0, 2.0, 2.5, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0)

        /** The room left past the highest and the lowest value drawn, as a share of the span between them. */
        private const val HEADROOM = 0.08

        /** How near past an end (a share of the span) a mark, and the floor, must be for the axis to end there. */
        private const val NEAR_MARK = 0.1
        private const val NEAR_FLOOR = 0.2

        /** The least span of an axis whose values give it none (all of them zero). */
        private const val LEAST_SPAN = 1.0

        /** Slack for a multiple of the step computed a hair past an end of the axis. */
        private const val ROUNDING = 1e-9

        /**
         * The axis of values from [min] to [max] (either not finite when there are none): through zero when [zero]
         * (a profit, above or below nothing gained), never below [floor] (a price or a value is never below 0, a
         * return never below -100%) unless a value is, and never spanning less than [least], so that the line of
         * values hardly changing stays calm in the plot's middle. Of the round steps that mark it three to six
         * times over, the one nearest to four steps wins, the larger step of two as near.
         */
        @JvmStatic
        fun of(min: Double, max: Double, zero: Boolean, floor: Double, least: Double): ChartScale {
            if (!min.isFinite() || !max.isFinite()) return ChartScale(0.0, LEAST_SPAN, LEAST_SPAN / 2)
            val drawn = if (zero) min(min, 0.0) to max(max, 0.0) else min to max
            val bottom = min(floor, drawn.first)
            val range = roomy(widened(drawn, zero, if (least > 0) least else LEAST_SPAN, bottom), zero, bottom)
            val power = 10.0.pow(floor(log10((range.second - range.first) / MOST_STEPS)))
            return ROUND.reversed().map { fitted(range, it * power, bottom) }
                .filter { it.steps() in FEWEST_STEPS..MOST_STEPS }
                .minByOrNull { abs(it.steps() - STEPS) }
                ?: fitted(range, PerformanceChartPainter.niceStep(range.second - range.first, STEPS), bottom)
        }

        /**
         * [range] marked every [step]: an end out to the next mark when that is near, the bottom down to [bottom]
         * (0 for a value, -100% for a return) when that is near.
         */
        private fun fitted(range: Range, step: Double, bottom: Double): ChartScale {
            val (from, to) = range
            val near = (to - from) * NEAR_MARK
            val below = floor(from / step + ROUNDING) * step
            val above = ceil(to / step - ROUNDING) * step
            val low = when {
                from - bottom <= (to - from) * NEAR_FLOOR -> bottom
                from - below <= near -> max(below, bottom)
                else -> from
            }
            return ChartScale(low, if (above - to <= near) above else to, step)
        }

        /**
         * The values [drawn] (from, to) spread to [span] when they span less: up from zero or down to it for a
         * profit ([zero]) on one side of it, else around their middle, but not below [bottom].
         */
        private fun widened(drawn: Range, zero: Boolean, span: Double, bottom: Double): Range {
            val (lo, hi) = drawn
            if (hi - lo >= span) return drawn
            val (from, to) = when {
                zero && lo == 0.0 -> 0.0 to span
                zero && hi == 0.0 -> -span to 0.0
                else -> (lo + hi) / 2 - span / 2 to (lo + hi) / 2 + span / 2
            }
            return if (from < bottom) bottom to to + (bottom - from) else from to to
        }

        /** [range] with room past both ends, not below [bottom]; a profit's ([zero]) zero needs none. */
        private fun roomy(range: Range, zero: Boolean, bottom: Double): Range {
            val (lo, hi) = range
            val room = (hi - lo) * HEADROOM
            val from = if (zero && lo == 0.0) lo else max(lo - room, bottom)
            val to = if (zero && hi == 0.0) hi else hi + room
            return from to to
        }
    }
}
