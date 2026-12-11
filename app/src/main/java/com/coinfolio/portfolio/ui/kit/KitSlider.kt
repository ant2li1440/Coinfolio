package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.coinfolio.portfolio.I18n
import java.util.function.IntConsumer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * A slider drawn by Compose as the platform's SeekBar drew it in the app's theme (seekBarStyle): the theme's track and
 * thumb, set and drawn as AbsSeekBar sets and draws them (SliderParts). A finger moves it as it moved a seek bar in a
 * scrolling form; a screen reader and the arrow keys step it as they stepped the seek bar.
 */

/** A screen reader's or a key's step is a twentieth of the range, at least 1, as AbsSeekBar steps. */
private const val STEPS = 20

/** A value a screen reader or a key sets is run to in 80ms, slowing down, as ProgressBar's animator runs it. */
private const val RUN_MS = 80
private val Decelerate = Easing { fraction -> 1 - (1 - fraction) * (1 - fraction) }

/** The thumb and track of a slider a finger drags: pressed. */
private val HELD = KitThemeDrawables.UNCHECKED + android.R.attr.state_pressed

/**
 * A slider from 0 to [most] at [value], said as [description] (translated) to a screen reader. A finger, a screen
 * reader or a key moving it tells [change] each new value; a finger lifted from it tells [done]. It takes the focus
 * only out of touch mode (keys), as a SeekBar is focusable but not in touch mode.
 */
@Composable
fun KitSlider(description: String, value: Int, most: Int, change: (Int) -> Unit, done: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val input = LocalInputModeManager.current
    val scope = rememberCoroutineScope()
    val slider = remember(context, most) { SliderState(SliderParts(context.theme), most, value, scope) }
    DisposableEffect(slider) { onDispose(slider.parts.drawn::release) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val state = if (slider.held) HELD else KitThemeDrawables.UNCHECKED
    SideEffect {
        slider.update(value, change, done, rtl)
        slider.parts.drawn.show(state)
    }
    LaunchedEffect(value) { slider.follow(value) }
    val said = I18n.tr(description) ?: description
    val radius = slider.parts.radius.let { if (it < 0) Dp.Unspecified else with(LocalDensity.current) { it.toDp() } }
    Layout(
        // Where the thumb is: a finger dragging it spreads the theme's ripple round it, as the seek bar's background.
        { Spacer(Modifier.indication(slider.interactions, ripple(bounded = false, radius = radius))) },
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = said
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..most.toFloat())
                setProgress(action = slider::setBy)
            }
            .focusProperties { canFocus = input.inputMode != InputMode.Touch }
            .focusable(interactionSource = slider.interactions)
            .onKeyEvent(slider::key)
            .pointerInput(slider) { awaitEachGesture { slide(slider, inScrollingContainer(view)) } }
            .drawWithContent {
                drawContent()
                // Read here, so each frame of the thumb's change draws the slider again.
                slider.parts.drawn.tick
                val at = slider.parts.place(size.width.toInt(), size.height.toInt(), slider.share(value), rtl)
                drawIntoCanvas { at.draw(it.nativeCanvas) }
            },
    ) { measurables, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
        val thumb = slider.parts.place(width, height, slider.share(value), rtl).ripple
        val spot = measurables[0].measure(Constraints.fixed(thumb.width(), thumb.height()))
        layout(width, height) { spot.place(thumb.left, thumb.top) }
    }
}

/**
 * One gesture on [slider], as AbsSeekBar took it: in a form that [scrolls], a drag starts only past the touch slop
 * across and a tap sets the value where it lands; elsewhere a drag starts at once. A drag sets the value as it goes;
 * a finger lifted, or a drag taken away (the form scrolls), ends it. A finger the form scrolls with before a drag
 * starts is taken from the slider, as ScrollView took a seek bar's touch: it sets nothing.
 */
private suspend fun AwaitPointerEventScope.slide(slider: SliderState, scrolls: Boolean) {
    val down = awaitFirstDown()
    var dragging = false
    fun drag(at: PointerInputChange) {
        dragging = true
        slider.hold(true)
        slider.track(at.position.x, size.width)
        at.consume()
    }
    if (!scrolls) drag(down)
    var held = true
    while (held) {
        val at = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
        held = at != null && at.pressed
        when {
            at == null -> Unit
            !at.pressed -> {
                // A cancelled touch (the form scrolls) comes as a finger lifted that is used already.
                slider.lift(at.position.x, size.width, cancelled = at.isConsumed, dragging = dragging)
                at.consume()
            }
            dragging -> {
                slider.track(at.position.x, size.width)
                at.consume()
            }
            abs(at.position.x - down.position.x) > viewConfiguration.touchSlop -> drag(at)
        }
        if (held && !dragging && taken(down.id)) return
    }
}

/**
 * Whether the form took the finger [id] to scroll with: it used the finger's change the slider left, as seen in the
 * last pass of the same change (after the form's).
 */
private suspend fun AwaitPointerEventScope.taken(id: PointerId): Boolean =
    awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == id }?.isConsumed == true

/** Whether [view] is inside a form that scrolls, as View.isInScrollingContainer asks. */
private fun inScrollingContainer(view: View): Boolean {
    var parent = view.parent
    while (parent is ViewGroup) {
        if (parent.shouldDelayChildPressedState()) return true
        parent = parent.parent
    }
    return false
}

/**
 * What a slider from 0 to [most] keeps between frames: where it is ([value], at once, as a seek bar's progress), the
 * run of its thumb to a value a screen reader or a key set, whether a finger holds it, and who hears it.
 */
private class SliderState(
    val parts: SliderParts,
    private val most: Int,
    start: Int,
    private val scope: CoroutineScope,
) {
    val interactions = MutableInteractionSource()
    var held by mutableStateOf(false)
        private set
    private var value = start
    private val run = Animatable(start.toFloat())
    private var change: (Int) -> Unit = {}
    private var lifted: () -> Unit = {}
    private var rtl = false
    private var press: PressInteraction.Press? = null
    private val step = max(1, (most.toFloat() / STEPS).roundToInt())

    /** The slider as composed last: its value, who hears it, its direction. */
    fun update(value: Int, change: (Int) -> Unit, done: () -> Unit, rtl: Boolean) {
        this.value = value
        this.change = change
        lifted = done
        this.rtl = rtl
    }

    /** A value set from outside, or by a finger, is drawn where it is at once. */
    suspend fun follow(value: Int) {
        if (run.targetValue != value.toFloat()) run.snapTo(value.toFloat())
    }

    /** Where the thumb is drawn, as a share of the range: at [at], or on its run there. */
    fun share(at: Int) = (if (run.isRunning) run.value else at.toFloat()) / most

    /** Moves the slider to [to] (kept in its range); false when it is there already, as setProgress told. */
    private fun move(to: Int, smoothly: Boolean): Boolean {
        val next = to.coerceIn(0, most)
        if (next == value) return false
        value = next
        if (smoothly) scope.launch { run.animateTo(next.toFloat(), tween(RUN_MS, easing = Decelerate)) }
        change(next)
        return true
    }

    /** A finger at [x] in a slider [width] pixels wide moves it there. */
    fun track(x: Float, width: Int) {
        move(parts.valueAt(x.roundToInt(), width, most, rtl), smoothly = false)
    }

    /**
     * The finger is lifted at [x]: a tap or a drag ends there. A touch taken away ([cancelled]) sets nothing, and ends
     * only a drag, as AbsSeekBar's ACTION_CANCEL.
     */
    fun lift(x: Float, width: Int, cancelled: Boolean, dragging: Boolean) {
        if (!cancelled) track(x, width)
        if (dragging) hold(false)
        if (!cancelled || dragging) lifted()
    }

    /** A finger takes hold of the slider, or lets go: it shows pressed, its ripple spreads. */
    fun hold(on: Boolean) {
        held = on
        if (on) {
            press = PressInteraction.Press(Offset.Zero).also(interactions::tryEmit)
        } else {
            press?.let { interactions.tryEmit(PressInteraction.Release(it)) }
            press = null
        }
    }

    /**
     * A screen reader sets it [to]: a whole value as it is; one between two whole values the way it goes, so that its
     * step of a twentieth of the range (3.5 of 70) moves it 4, as the seek bar stepped.
     */
    fun setBy(to: Float): Boolean = move((if (to > value) ceil(to) else floor(to)).toInt(), smoothly = true)

    /** The arrow keys, and minus and plus, step it as AbsSeekBar stepped it, right to left the other way. */
    fun key(event: KeyEvent): Boolean {
        val sign = when (event.key) {
            Key.DirectionLeft, Key.Minus -> -1
            Key.DirectionRight, Key.Plus, Key.Equals -> 1
            else -> 0
        }
        val way = if (rtl) -sign else sign
        return way != 0 && event.type == KeyEventType.KeyDown && move(value + step * way, smoothly = true)
    }
}

/**
 * A slider for a dialog's form ([KitSlider]) from 0 to [most], said as [description] to a screen reader. Only made
 * from code, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitSliderView(context: Context, private val description: String, private val most: Int) :
    AbstractComposeView(context) {
    private var shown by mutableIntStateOf(0)
    private var change: IntConsumer? = null
    private var done: Runnable? = null

    /** Where it is. Set from code, no one is told: a seek bar's setProgress told its listener it was not the user. */
    var value: Int
        get() = shown
        set(to) {
            Snapshot.withMutableSnapshot { shown = to.coerceIn(0, most) }
        }

    /** [change] hears each value a finger, a screen reader or a key moves it to. */
    fun setOnChange(change: IntConsumer) {
        this.change = change
    }

    /** [done] hears a finger lifted from it, as onStopTrackingTouch heard it. */
    fun setOnDone(done: Runnable) {
        this.done = done
    }

    private fun moved(to: Int) {
        shown = to
        change?.accept(to)
    }

    @Composable
    override fun Content() = KitSlider(description, shown, most, ::moved) { done?.run() }
}
