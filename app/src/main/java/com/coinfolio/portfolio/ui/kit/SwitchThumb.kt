package com.coinfolio.portfolio.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/*
 * The thumb of a switch drawn by Compose ([KitSwitch]) and a finger on it, as the platform's Switch takes one: a finger
 * that lands on the thumb and goes further than the touch slop drags it; let go, the switch turns the way a quick
 * flick went, or else to the side the thumb is nearer, and the thumb slides there.
 */

/** The thumb slides to its new place in 250ms, eased in and out, as Switch's animator moves it. */
private const val SLIDE_MS = 250
private const val HALF = 0.5f

/** A finger lifted this long after its last move had stopped (the platform's VelocityTracker), in ms. */
private const val STOPPED_MS = 40
private val AccelerateDecelerate = Easing { fraction -> (cos((fraction + 1) * PI) / 2).toFloat() + HALF }

/**
 * Where a switch's thumb is on its way (0 off, 1 on): where a finger holds it, or sliding to the place of the switch's
 * state. [fling] is how fast, in pixels a second, a finger lets go for the switch to turn the way it went.
 */
internal class SwitchThumb(private val parts: SwitchParts, private val scope: CoroutineScope, on: Boolean, fling: Int) {
    private val run = Animatable(if (on) 1f else 0f)
    private var held by mutableStateOf<Float?>(null)
    private val fling = fling.toFloat()
    private var on = on
    private var change: (Boolean) -> Unit = {}
    private var direction = LayoutDirection.Ltr

    /** Where the thumb is now. */
    val at: Float get() = held ?: run.value

    /** What the switch is now, what hears it turned over, and which way it reads. */
    fun update(on: Boolean, change: (Boolean) -> Unit, direction: LayoutDirection) {
        this.on = on
        this.change = change
        this.direction = direction
    }

    /**
     * The thumb slides from where it is (or is held) to [on]'s place, as Switch's animator slides it, unless it is
     * there or on its way there already.
     */
    fun slide(on: Boolean) {
        val to = if (on) 1f else 0f
        val from = held
        if (from == null && run.targetValue == to) return
        // At once, so the thumb is never drawn back where it was before the finger moved it.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (from != null) run.snapTo(from)
            if (held == from) held = null
            run.animateTo(to, tween(SLIDE_MS, easing = AccelerateDecelerate))
        }
    }

    /** Whether a finger at [at] on a switch [size] big is on the thumb, [slop] round it (Switch.hitThumb). */
    fun hits(size: IntSize, at: Offset, slop: Float) =
        parts.place(size.width, size.height, this.at, direction).hits(at.x, at.y, slop)

    /**
     * The finger holding the thumb went [by] pixels across: the thumb goes as far along its way, to no further than
     * its ends. True when it moved (Switch then counts the finger's next move from here).
     */
    fun drag(by: Float): Boolean {
        val range = parts.range
        val step = (if (range != 0) by / range else sign(by)) * if (direction == LayoutDirection.Rtl) -1 else 1
        val to = (at + step).coerceIn(0f, 1f)
        if (to == at) return false
        held = to
        return true
    }

    /**
     * The finger let go of the thumb going [velocity] pixels a second across: the switch turns the way a quick flick
     * went, or else to the side the thumb is nearer; [cancelled] (the finger taken away), it stays as it was.
     */
    fun letGo(velocity: Float, cancelled: Boolean) {
        val next = when {
            cancelled -> on
            abs(velocity) > fling -> (velocity > 0) != (direction == LayoutDirection.Rtl)
            else -> at > HALF
        }
        slide(next)
        if (next != on) change(next)
    }
}

/**
 * One finger on a switch as Switch's onTouchEvent takes it: if it lands on the thumb and then goes further than the
 * touch slop across (or up or down), it drags the thumb until it is lifted; a tap is left to the switch's own click.
 * A finger that what holds the switch (a form that scrolls) takes as it goes so far is left to it, as ScrollView took
 * the touch from a Switch before the Switch saw it go so far: the thumb is not dragged.
 */
internal suspend fun AwaitPointerEventScope.dragThumb(thumb: SwitchThumb) {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (!thumb.hits(size, down.position, viewConfiguration.touchSlop)) return
    val grip = Grip(thumb, down, viewConfiguration.touchSlop)
    while (grip.held) {
        grip.take(awaitPointerEvent().changes.firstOrNull { it.id == down.id })
        if (!grip.starting) continue
        // Past the slop, seen again once all that holds the switch has seen it too.
        grip.start(awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id })
    }
}

/** A finger that landed on the thumb ([down]), until it is lifted. */
private class Grip(private val thumb: SwitchThumb, down: PointerInputChange, private val slop: Float) {
    private val tracker = VelocityTracker().apply { addPointerInputChange(down) }
    private var last = down.uptimeMillis

    /** Where the finger was when the thumb last moved (Switch's mTouchX and mTouchY). */
    private var from = down.position
    private var dragging = false
    var held = true
        private set

    /** The finger just went past the slop: the thumb is dragged unless what holds the switch takes it ([start]). */
    var starting = false
        private set

    /** The finger's next [change]; none when it went without being lifted. */
    fun take(change: PointerInputChange?) {
        val moved = change?.let { it.position - from } ?: Offset.Zero
        when {
            change == null || !change.pressed -> {
                held = false
                // A finger taken away (the form scrolled instead) comes as a lift already used. Only a drag's lift is
                // used here: one without a drag is a tap, left to the switch's click.
                if (dragging) {
                    thumb.letGo(speed(change), cancelled = change?.isConsumed != false)
                    change?.consume()
                }
            }
            dragging -> {
                track(change)
                if (thumb.drag(moved.x)) from = change.position
                change.consume()
            }
            else -> {
                track(change)
                // Not used yet: what holds the switch sees it first ([start]).
                starting = abs(moved.x) > slop || abs(moved.y) > slop
            }
        }
    }

    /**
     * The finger's [change] past the slop as it is once all that holds the switch has seen it: used there (a form
     * scrolled with it), the finger is let go and the thumb stays; else the thumb is dragged from here.
     */
    fun start(change: PointerInputChange?) {
        starting = false
        if (change == null || change.isConsumed) {
            held = false
            return
        }
        dragging = true
        from = change.position
        change.consume()
    }

    private fun track(change: PointerInputChange) {
        tracker.addPointerInputChange(change)
        last = change.uptimeMillis
    }

    /**
     * How fast, in pixels a second, the finger went across when it was lifted ([up]), as the platform's VelocityTracker
     * works it out: the lift itself tells nothing, and a lift long after the last move means the finger had stopped.
     */
    private fun speed(up: PointerInputChange?): Float =
        if (up == null || up.uptimeMillis - last > STOPPED_MS) 0f else tracker.calculateVelocity().x
}
