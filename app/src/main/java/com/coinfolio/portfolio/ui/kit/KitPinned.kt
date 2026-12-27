package com.coinfolio.portfolio.ui.kit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import java.util.function.BooleanSupplier
import java.util.function.IntSupplier
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * A part of a page that stays in sight (a row of tabs): once the page is scrolled past it, it stays at the page's
 * top over what scrolls under it, on the page's colour. What follows it on the page is what it chooses between: a
 * finger moved sideways over the page moves that along and, far or fast enough, steps to the choice beside ([Pin]).
 */
interface Pinned : PagePart {
    val pin: Pin
}

/** The choices a [Pinned] part chooses between, as a swipe sideways steps through them. */
interface Sideways {
    /** Whether there is a choice [step] from the one shown: 1 is the next, -1 the one before. */
    fun has(step: Int): Boolean

    /** Shows the choice [step] from the one shown; it tells the pin so ([Pin.entered]). */
    fun go(step: Int)
}

/**
 * What a [Pinned] part and the page share: where the part is on the page, how far a finger has moved what follows
 * it sideways, and its way back. The page's colour is [backdrop]; with no [motion] nothing moves by itself.
 */
class Pin(private val sideways: Sideways, private val backdrop: IntSupplier, private val motion: BooleanSupplier) {
    /** How far down the scrolled page the part is, in pixels, once it is laid out. */
    private val top = mutableFloatStateOf(0f)

    /** How far right of its place what follows the part is drawn, in pixels (left, if negative). */
    private val moved = mutableFloatStateOf(0f)

    /** What was asked of the page last ([Motion] does it). */
    private val asked = mutableStateOf(Ask(0, rewind = false, held = false))

    /** What scrolls the page, while the part is on one. */
    internal var scroll: ScrollState? = null

    /** Pixels in a dp, as the page is drawn. */
    private var density = 1f

    internal val shift: Float get() = moved.floatValue

    /** How opaque what follows the part is drawn: fainter the further it is from its place. */
    internal val opacity: Float get() = 1f - min(1f, abs(shift) / (FADE_DP * density)) * FADED

    internal val color: Int get() = backdrop.asInt

    /** The part is laid out [y] pixels down the scrolled page. */
    internal fun placed(y: Float) {
        top.floatValue = y
    }

    /** How far below its place the part is drawn, to stay in sight: as far as the page is scrolled past it. */
    internal val sunk: Float get() = ((scroll?.value ?: 0) - top.floatValue).coerceAtLeast(0f)

    /**
     * Another choice is shown, [step] from the one before: it comes in from the side it is on (the next from the
     * right), and a page scrolled past the part goes back to it, so the choice is seen from its start.
     */
    fun entered(step: Int) {
        moved.floatValue = if (motion.asBoolean) step.sign * ENTER_DP * density else 0f
        ask(rewind = true, held = false)
    }

    /** A finger holds what follows the part [across] pixels from where it came down (to the right, if positive). */
    internal fun dragged(across: Float) {
        if (!asked.value.held) ask(rewind = false, held = true)
        // With no choice on that side it follows the finger a part of the way.
        moved.floatValue = if (sideways.has(stepOf(across))) across else across * EDGE
    }

    /**
     * The finger is lifted [across] pixels from where it came down, moving at [speed] pixels a second: far or fast
     * enough, the choice on that side is shown; otherwise what follows goes back to its place.
     */
    internal fun released(across: Float, speed: Float) {
        val step = stepOf(across)
        val far = abs(across) > FAR_DP * density
        val flung = abs(speed) > FAST_DP * density && speed.sign == across.sign
        if ((far || flung) && sideways.has(step)) sideways.go(step) else dropped()
    }

    /** The finger's touch is taken away: what follows goes back to its place. */
    internal fun dropped() {
        if (!motion.asBoolean) moved.floatValue = 0f
        ask(rewind = false, held = false)
    }

    /** A finger moved left asks for the next choice. */
    private fun stepOf(across: Float) = if (across < 0f) 1 else -1

    private fun ask(rewind: Boolean, held: Boolean) {
        asked.value = Ask(asked.value.count + 1, rewind, held)
    }

    /** Does what was asked last, where the page is composed: the way back of what follows the part. */
    @Composable
    internal fun Motion() {
        val pixels = LocalDensity.current.density
        SideEffect { density = pixels }
        val ask = asked.value
        LaunchedEffect(ask) {
            if (ask.held) return@LaunchedEffect
            // Once: a page drawn anew finishes the way back and stays where it is scrolled.
            if (ask.rewind && !ask.served) rewind()
            ask.served = true
            if (moved.floatValue == 0f) return@LaunchedEffect
            val back = tween<Float>(BACK_MILLIS, easing = FastOutSlowInEasing)
            animate(moved.floatValue, 0f, animationSpec = back) { value, _ ->
                if (asked.value === ask) moved.floatValue = value
            }
        }
    }

    /** A page scrolled past the part goes back to where the part is at its top. */
    private suspend fun rewind() {
        val page = scroll ?: return
        val place = top.floatValue.roundToInt()
        if (page.value > place) page.scrollTo(place)
    }

    private class Ask(val count: Int, val rewind: Boolean, val held: Boolean) {
        var served = false
    }

    private companion object {
        /** A choice comes in from this far to its side (dp). */
        const val ENTER_DP = 40

        /** What follows the part is at its faintest this far from its place (dp), and then this much fainter. */
        const val FADE_DP = 160
        const val FADED = .7f

        /** A finger lifted this far from where it came down (dp), or moving this fast (dp a second), steps. */
        const val FAR_DP = 72
        const val FAST_DP = 500

        /** How much of the finger's way what follows goes where there is no choice on that side. */
        const val EDGE = .25f
        const val BACK_MILLIS = 220
    }
}

/**
 * A finger moved sideways over the page moves what follows [pin]'s part with it. The touch is the page's until it
 * has gone further across than the touch slop; a touch something on the page has taken by then (the page itself,
 * scrolled as soon as the finger has gone that far down; a chart picking its dates; a table scrolled sideways) or
 * a second finger joins (a pinch) is left alone. Once it is the swipe's, nothing under it sees it move.
 */
internal fun Modifier.swipedSideways(pin: Pin): Modifier = pointerInput(pin) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val speed = VelocityTracker()
        var taken = false
        var finger = awaitFinger(down, taken)
        while (finger != null && finger.pressed) {
            speed.addPosition(finger.uptimeMillis, finger.position)
            val way = finger.position - down.position
            if (!taken && abs(way.x) > slop) taken = true
            if (taken) {
                finger.consume()
                pin.dragged(way.x)
            }
            finger = awaitFinger(down, taken)
        }
        if (!taken) return@awaitEachGesture
        if (finger == null) {
            pin.dropped()
        } else {
            // Lifted: nothing under it takes the lift for a tap.
            finger.consume()
            speed.addPosition(finger.uptimeMillis, finger.position)
            pin.released(finger.position.x - down.position.x, speed.calculateVelocity().x)
        }
    }
}

/**
 * The next move of the finger that came [down], or null once the touch is no longer a swipe's: the finger is gone,
 * another has joined it, or (before it is [taken]) something on the page has taken it. A swipe's own moves are seen
 * before the page sees them.
 */
private suspend fun AwaitPointerEventScope.awaitFinger(down: PointerInputChange, taken: Boolean): PointerInputChange? {
    val event = awaitPointerEvent(if (taken) PointerEventPass.Initial else PointerEventPass.Main)
    val finger = event.changes.firstOrNull { it.id == down.id }
    val alone = event.changes.count { it.pressed } <= 1
    return finger?.takeIf { alone && (taken || !it.isConsumed) }
}
