package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope

/**
 * Two fingers spread apart or pinched together over the chart of a page step its period: each time the distance
 * between them grows by [STEP] times the period gets one step shorter, each time it shrinks as much one step longer.
 *
 * The page ([PageView]) follows its touches from above what it shows, so one gesture goes on while the page is drawn
 * anew at each step, as a chosen period draws it: the chart under the fingers is then another one, which holds its
 * place here ([hold]) as the one before it did. From the moment a second finger comes down until the last one lifts
 * the touches are the pinch's: the chart picks no date and the page does not scroll.
 */
class PinchSteps {
    /**
     * A chart that steps: where it is in the window, once it is laid out ([place]), and what a step does ([step]
     * hears -1 for a shorter period, 1 for a longer one, and says whether the period changed).
     */
    class Target(val step: (Int) -> Boolean) {
        var place: Rect? = null
    }

    private var target: Target? = null

    /** Where the page is in the window, once it is laid out. */
    var origin = Offset.Zero

    /** [chart] is the chart the fingers step from now on. */
    fun hold(chart: Target) {
        target = chart
    }

    /** [chart] is gone from the page: no chart steps, unless another has been held since. */
    fun release(chart: Target) {
        if (target === chart) target = null
    }

    /** Follows the page's touches ([scope]); [tick] is felt at each step that changes the period. */
    suspend fun follow(scope: PointerInputScope, tick: () -> Unit) = scope.awaitEachGesture {
        // Seen before what the page shows sees it, so a pinch can keep the touches to itself.
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (target?.place?.contains(origin + first.position) != true) return@awaitEachGesture
        var pair: Pair<PointerId, PointerId>? = null
        var from = 0f
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val down = event.changes.filter { it.pressed }
            if (down.size > 1) {
                val span = (down[0].position - down[1].position).getDistance()
                val fingers = down[0].id to down[1].id
                val steps = if (fingers == pair) steps(span, from) else 0
                // Each step is measured from where the fingers were at the step before.
                if (fingers != pair || steps != 0 || from <= 0f) from = span
                pair = fingers
                if (steps != 0 && target?.step?.invoke(steps) == true) tick()
                pinching = true
            }
            if (pinching) event.changes.forEach { it.consume() }
        } while (down.isNotEmpty())
    }

    private companion object {
        /** How many times farther apart (or closer) the fingers go for one step. */
        const val STEP = 1.4f

        /** -1: the fingers are [STEP] times farther apart than [from], 1: as much closer, 0: neither. */
        fun steps(span: Float, from: Float) = when {
            from <= 0f -> 0
            span >= from * STEP -> -1
            span * STEP <= from -> 1
            else -> 0
        }
    }
}

/** The pinch that steps the period of the page's chart; none outside a page (a part drawn alone). */
val LocalPinchSteps = staticCompositionLocalOf<PinchSteps?> { null }
