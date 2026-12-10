package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import com.coinfolio.portfolio.I18n
import java.util.function.Consumer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/*
 * A switch drawn by Compose as the platform's Switch drew it in the app's theme: its text at the start, at 14sp, and
 * the theme's track and thumb (switchStyle) at the end, measured, placed and drawn as Switch measures, places and
 * draws them; a tap anywhere on it turns it over, and the thumb slides to its new place.
 */

/** A switch is at least 48dp high (setMinHeight), its text centred in it. */
private const val SWITCH_MIN_DP = 48
private const val SWITCH_SP = 14

/** The thumb slides to its new place in 250ms, eased in and out, as Switch's animator moves it. */
private const val SLIDE_MS = 250
private const val HALF = 0.5f
private val AccelerateDecelerate = Easing { fraction -> (cos((fraction + 1) * PI) / 2).toFloat() + HALF }

/**
 * A switch saying [label] (translated) in [ink], on when [checked]; a tap tells [change] the other state. A screen
 * reader hears it as a switch.
 */
@Composable
fun KitSwitch(label: String, checked: Boolean, ink: Int, change: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val parts = remember(context) { SwitchParts(context.theme) }
    DisposableEffect(parts) { onDispose(parts::release) }
    SideEffect { parts.show(checked) }
    val place = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) { place.animateTo(if (checked) 1f else 0f, tween(SLIDE_MS, easing = AccelerateDecelerate)) }
    val interactions = remember { MutableInteractionSource() }
    val said = I18n.tr(label) ?: label
    val least = kitPixels(SWITCH_MIN_DP)
    Layout(
        {
            BasicText(said, style = platformType(SWITCH_SP).copy(color = Color(ink)))
            // Where the thumb is: a press spreads round it, as the switch's own background spread round its thumb.
            Spacer(Modifier.indication(interactions, ripple(bounded = false)))
        },
        modifier
            .toggleable(checked, interactions, null, role = Role.Switch, onValueChange = change)
            .drawWithContent {
                drawContent()
                // Read here, so each frame of the thumb's change draws the switch again.
                parts.tick
                val at = parts.place(size.width.toInt(), size.height.toInt(), place.value, layoutDirection)
                drawIntoCanvas { at.draw(it.nativeCanvas) }
            },
    ) { measurables, constraints ->
        val beside = parts.padding(said.isNotEmpty())
        val room = if (constraints.hasBoundedWidth) max(0, constraints.maxWidth - beside) else Constraints.Infinity
        val text = measurables[0].measure(Constraints(maxWidth = room))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else text.width + beside
        val height = constraints.constrainHeight(maxOf(text.height, least.roundToPx(), parts.height))
        val thumb = measurables[1].measure(Constraints.fixed(parts.thumbSize.width, parts.thumbSize.height))
        layout(width, height) {
            text.placeRelative(0, (height - text.height) / 2)
            // Read as the thumb is placed, so its slide places it again without measuring the switch anew.
            val at = parts.place(width, height, place.value, layoutDirection)
            thumb.place(at.thumb.left, at.thumb.top)
        }
    }
}

/**
 * The theme's switch (switchStyle): a copy of its track and thumb for this switch, their padding and the thumb's
 * optical insets, and the room they take, as Switch works them out. The thumb's change from off to on runs as the
 * drawable runs it, frame by frame: [tick] counts the frames, so the switch is drawn again for each.
 */
private class SwitchParts(theme: Resources.Theme) : Drawable.Callback {
    val thumb: Drawable
    val track: Drawable
    private val minWidth: Int
    private val gap: Int
    private val thumbPadding = Rect()
    private val trackPadding = Rect()
    private val insets = Rect()

    /** The thumb's width without its padding, and the room the switch takes beside the text. */
    private val thumbWidth: Int
    private val width: Int
    val height: Int

    /** The thumb's whole size, its padding with it. */
    val thumbSize: IntSize

    var tick by mutableIntStateOf(0)
    private val frames = Handler(Looper.getMainLooper())
    private var shown: IntArray? = null

    init {
        val style = theme.obtainStyledAttributes(null, ATTRIBUTES, android.R.attr.switchStyle, 0)
        thumb = requireNotNull(style.getDrawable(ATTRIBUTES.indexOf(android.R.attr.thumb))).mutate()
        track = requireNotNull(style.getDrawable(ATTRIBUTES.indexOf(android.R.attr.track))).mutate()
        minWidth = style.getDimensionPixelSize(ATTRIBUTES.indexOf(android.R.attr.switchMinWidth), 0)
        gap = style.getDimensionPixelSize(ATTRIBUTES.indexOf(android.R.attr.switchPadding), 0)
        style.recycle()
        thumb.callback = this
        thumb.getPadding(thumbPadding)
        track.getPadding(trackPadding)
        // Android 10 tells a drawable's optical insets; before it, the theme's thumb has them as its padding.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            thumb.opticalInsets.let { insets.set(it.left, it.top, it.right, it.bottom) }
        } else {
            insets.set(thumbPadding)
        }
        thumbWidth = max(0, thumb.intrinsicWidth - thumbPadding.left - thumbPadding.right)
        val start = max(trackPadding.left, insets.left)
        val end = max(trackPadding.right, insets.right)
        width = max(minWidth, 2 * thumbWidth + start + end)
        height = max(track.intrinsicHeight, thumb.intrinsicHeight)
        thumbSize = IntSize(thumbWidth + thumbPadding.left + thumbPadding.right, height)
    }

    /** The room the switch takes beside the text, and the gap before it when there is text (compound padding). */
    fun padding(text: Boolean) = width + if (text) gap else 0

    /**
     * The state of a switch the user can use, [checked] or not, in a window that has the focus: at once the first
     * time, as a new Switch shows it; after that, the thumb changes as its drawable runs the change.
     */
    fun show(checked: Boolean) {
        val state = if (checked) CHECKED else UNCHECKED
        if (shown?.contentEquals(state) == true) return
        val first = shown == null
        shown = state
        thumb.state = state
        track.state = state
        if (first) {
            thumb.jumpToCurrentState()
            track.jumpToCurrentState()
        }
    }

    /**
     * The track and thumb set in a switch [width] by [height] pixels, the thumb at [place] (0 off, 1 on) of its way:
     * the switch at the end, centred in the height, the track inside the thumb's optical insets, as Switch sets them.
     */
    fun place(width: Int, height: Int, place: Float, direction: LayoutDirection): Placed {
        val insetStart = max(0, insets.left - trackPadding.left)
        val insetEnd = max(0, insets.right - trackPadding.right)
        val rtl = direction == LayoutDirection.Rtl
        val left = if (rtl) insetStart else width - insetEnd - this.width + insetStart + insetEnd
        val right = left + this.width - insetStart - insetEnd
        val top = height / 2 - this.height / 2
        val bottom = top + this.height
        val range = this.width - thumbWidth - trackPadding.left - trackPadding.right - insets.left - insets.right
        val offset = ((if (rtl) 1 - place else place) * range + HALF).toInt()
        val trackBounds = Rect(
            left + max(0, insets.left - trackPadding.left),
            top + max(0, insets.top - trackPadding.top),
            right - max(0, insets.right - trackPadding.right),
            bottom - max(0, insets.bottom - trackPadding.bottom),
        )
        val thumbStart = left + offset + trackPadding.left
        val thumbEnd = thumbStart + thumbWidth + thumbPadding.right
        return Placed(trackBounds, Rect(thumbStart - thumbPadding.left, top, thumbEnd, bottom))
    }

    /** Where the track and the thumb are drawn. */
    inner class Placed(private val trackAt: Rect, val thumb: Rect) {
        fun draw(canvas: android.graphics.Canvas) {
            track.bounds = trackAt
            this@SwitchParts.thumb.bounds = thumb
            track.draw(canvas)
            this@SwitchParts.thumb.draw(canvas)
        }
    }

    /** The switch has left the screen: the thumb's frames stop. */
    fun release() {
        thumb.callback = null
        frames.removeCallbacksAndMessages(null)
    }

    override fun invalidateDrawable(who: Drawable) {
        tick++
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        frames.postAtTime(what, who, `when`)
    }

    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        frames.removeCallbacks(what, who)
    }

    private companion object {
        /** What the switch style gives, in the order the platform asks for them (by their numbers). */
        val ATTRIBUTES = intArrayOf(
            android.R.attr.thumb,
            android.R.attr.track,
            android.R.attr.switchMinWidth,
            android.R.attr.switchPadding,
        ).sortedArray()

        /** The states of a switch the user can use, checked or not, in a window that has the focus. */
        val UNCHECKED = intArrayOf(android.R.attr.state_window_focused, android.R.attr.state_enabled)
        val CHECKED = UNCHECKED + android.R.attr.state_checked
    }
}

/**
 * A switch for a dialog's form ([KitSwitch]): [label] in [ink], off at first. [setChecked] turns it over as a tap
 * does, and [setOnCheckedChange] hears each change, as Switch's listener heard it; [recolor] gives its text the colour
 * of a new theme. Only made from code, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitSwitchView(context: Context, private val label: String, ink: Int) : AbstractComposeView(context) {
    private var on by mutableStateOf(false)
    private var tone by mutableIntStateOf(ink)
    private var listener: Consumer<Boolean>? = null

    /** Whether it is on. A change comes from outside Compose: it is written in a snapshot of its own. */
    var isChecked: Boolean
        get() = on
        set(value) {
            if (value == on) return
            Snapshot.withMutableSnapshot { on = value }
            listener?.accept(value)
        }

    fun setOnCheckedChange(change: Consumer<Boolean>) {
        listener = change
    }

    /** The dialog was restyled for a new theme: the text takes its [ink]. */
    fun recolor(ink: Int) {
        Snapshot.withMutableSnapshot { tone = ink }
    }

    @Composable
    override fun Content() = KitSwitch(label, on, tone, { isChecked = it })
}
