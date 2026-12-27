package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Two fingers spread apart or pinched together over a chart of a page stretch it, as far as they move, and moved
 * sideways together they slide it: the chart hears how many times farther apart (or closer) they are than a moment
 * ago, and where along it their middle was then and is now ([Stretch.stretch]), every time they have moved by
 * [LEAST_MOVE] of their distance or their middle by [LEAST_SLIDE_DP], and that they have lifted ([Stretch.rest]).
 * A page can have more than one chart that stretches (the history's, the bars of the months): the fingers stretch
 * the one the first of them came down on.
 *
 * The page ([PageView]) follows its touches from above what it shows, so one gesture goes on while the chart, or
 * the page around it, is drawn anew: the chart under the fingers is then another one of the same [Target.kind],
 * which holds its place here ([hold]) as the one before it did. From the moment a second finger comes down until
 * the last one lifts the touches are the pinch's: the chart picks no date and the page does not scroll.
 */
class PinchZoom {
    /** What a pinch does to the chart under it. */
    interface Stretch {
        /**
         * The fingers are [apart] times farther apart than a moment ago (below 1: closer), and their middle, which
         * was [from] this far along the chart then, is [at] this far along it now: 0 at its left end, 1 at its
         * right. True when the chart came to a place worth feeling: a tick is felt.
         */
        fun stretch(apart: Float, from: Float, at: Float): Boolean

        /** The fingers have lifted. */
        fun rest()
    }

    /**
     * A chart that stretches: where it is in the window, once it is laid out ([place]), what a pinch does, and how
     * far [along] it a place is that is so many pixels from its left edge (0 at its left end, 1 at its right).
     * [kind] tells the charts of a page apart: the history's is [CHART].
     */
    class Target(val stretch: Stretch, val kind: String = CHART, private val along: (Float) -> Float) {
        var place: Rect? = null

        /**
         * The fingers are [apart] times farther apart than a moment ago, and their middle, which was at [before] in
         * the window then, is at [x] now.
         */
        fun stretch(apart: Float, before: Float, x: Float): Boolean {
            val left = place?.left ?: 0f
            return stretch.stretch(apart, along(before - left), along(x - left))
        }
    }

    /** The charts of the page that stretch, the one held last at the end. */
    private val targets = ArrayList<Target>()

    /** Where the page is in the window, once it is laid out. */
    var origin = Offset.Zero

    /** [chart] is a chart the fingers stretch from now on, in place of one of its kind held before. */
    fun hold(chart: Target) {
        targets.remove(chart)
        targets.add(chart)
    }

    /** [chart] is gone from the page: the fingers stretch none of its kind, unless another is held. */
    fun release(chart: Target) {
        targets.remove(chart)
    }

    /** The chart of [kind] that stretches now: the one held last. */
    internal fun held(kind: String) = targets.lastOrNull { it.kind == kind }

    /** Follows the page's touches ([scope]); [tick] is felt where the chart says so. */
    suspend fun follow(scope: PointerInputScope, tick: () -> Unit) = scope.awaitEachGesture {
        // Seen before what the page shows sees it, so a pinch can keep the touches to itself.
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val under = targets.lastOrNull { it.place?.contains(origin + first.position) == true }
        val kind = under?.kind ?: return@awaitEachGesture
        // Fingers closer than this count as this far apart: almost touching, a hair's move would be many times.
        val least = LEAST_SPAN_DP.dp.toPx()
        val slide = LEAST_SLIDE_DP.dp.toPx()
        var pair: Pair<PointerId, PointerId>? = null
        var from = 0f
        var where = 0f
        var pinching = false
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val down = event.changes.filter { it.pressed }
                if (down.size > 1) {
                    val span = (down[0].position - down[1].position).getDistance().coerceAtLeast(least)
                    val middle = origin.x + (down[0].position.x + down[1].position.x) / 2
                    val fingers = down[0].id to down[1].id
                    if (fingers != pair) {
                        from = span
                        where = middle
                    } else if (abs(span / from - 1f) >= LEAST_MOVE || abs(middle - where) >= slide) {
                        // Each move is measured from where the fingers were at the move before.
                        if (held(kind)?.stretch(span / from, where, middle) == true) tick()
                        from = span
                        where = middle
                    }
                    pair = fingers
                    pinching = true
                }
                if (pinching) event.changes.forEach { it.consume() }
            } while (down.isNotEmpty())
        } finally {
            // Also when the page goes away under the fingers: the next pinch starts anew.
            if (pinching) held(kind)?.stretch?.rest()
        }
    }

    companion object {
        /** The kind of the chart of the value's history. */
        const val CHART = "chart"

        /** The fingers have moved once their distance has changed by this part of it. */
        private const val LEAST_MOVE = .005f

        /** The least distance between two fingers that is told apart (dp). */
        private const val LEAST_SPAN_DP = 24

        /** The fingers have slid once their middle has moved this far sideways (dp). */
        private const val LEAST_SLIDE_DP = 2
    }
}

/** The pinch that stretches the page's chart; none outside a page (a part drawn alone). */
val LocalPinchZoom = staticCompositionLocalOf<PinchZoom?> { null }
