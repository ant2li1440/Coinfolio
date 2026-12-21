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
 * Two fingers spread apart or pinched together over the chart of a page stretch it, as far as they move: the chart
 * hears how many times farther apart (or closer) they are than a moment ago ([Stretch.stretch]), every time they
 * have moved by [LEAST_MOVE] of their distance, and that they have lifted ([Stretch.rest]).
 *
 * The page ([PageView]) follows its touches from above what it shows, so one gesture goes on while the chart, or
 * the page around it, is drawn anew: the chart under the fingers is then another one, which holds its place here
 * ([hold]) as the one before it did. From the moment a second finger comes down until the last one lifts the
 * touches are the pinch's: the chart picks no date and the page does not scroll.
 */
class PinchZoom {
    /** What a pinch does to the chart under it. */
    interface Stretch {
        /**
         * The fingers are [apart] times farther apart than a moment ago (below 1: closer). True when the chart came
         * to a place worth feeling: a tick is felt.
         */
        fun stretch(apart: Float): Boolean

        /** The fingers have lifted. */
        fun rest()
    }

    /** A chart that stretches: where it is in the window, once it is laid out ([place]), and what a pinch does. */
    class Target(val stretch: Stretch) {
        var place: Rect? = null
    }

    private var target: Target? = null

    /** Where the page is in the window, once it is laid out. */
    var origin = Offset.Zero

    /** [chart] is the chart the fingers stretch from now on. */
    fun hold(chart: Target) {
        target = chart
    }

    /** [chart] is gone from the page: no chart stretches, unless another has been held since. */
    fun release(chart: Target) {
        if (target === chart) target = null
    }

    /** Follows the page's touches ([scope]); [tick] is felt where the chart says so. */
    suspend fun follow(scope: PointerInputScope, tick: () -> Unit) = scope.awaitEachGesture {
        // Seen before what the page shows sees it, so a pinch can keep the touches to itself.
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (target?.place?.contains(origin + first.position) != true) return@awaitEachGesture
        // Fingers closer than this count as this far apart: almost touching, a hair's move would be many times.
        val least = LEAST_SPAN_DP.dp.toPx()
        var pair: Pair<PointerId, PointerId>? = null
        var from = 0f
        var pinching = false
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val down = event.changes.filter { it.pressed }
                if (down.size > 1) {
                    val span = (down[0].position - down[1].position).getDistance().coerceAtLeast(least)
                    val fingers = down[0].id to down[1].id
                    if (fingers != pair) {
                        from = span
                    } else if (abs(span / from - 1f) >= LEAST_MOVE) {
                        // Each move is measured from where the fingers were at the move before.
                        if (target?.stretch?.stretch(span / from) == true) tick()
                        from = span
                    }
                    pair = fingers
                    pinching = true
                }
                if (pinching) event.changes.forEach { it.consume() }
            } while (down.isNotEmpty())
        } finally {
            // Also when the page goes away under the fingers: the next pinch starts anew.
            if (pinching) target?.stretch?.rest()
        }
    }

    private companion object {
        /** The fingers have moved once their distance has changed by this part of it. */
        const val LEAST_MOVE = .005f

        /** The least distance between two fingers that is told apart (dp). */
        const val LEAST_SPAN_DP = 24
    }
}

/** The pinch that stretches the page's chart; none outside a page (a part drawn alone). */
val LocalPinchZoom = staticCompositionLocalOf<PinchZoom?> { null }
