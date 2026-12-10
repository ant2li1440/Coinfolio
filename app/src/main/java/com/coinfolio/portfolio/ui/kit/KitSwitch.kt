package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.awaitEachGesture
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import com.coinfolio.portfolio.I18n
import kotlin.math.max

/*
 * A switch drawn by Compose as the platform's Switch drew it in the app's theme: its text at the start, at 14sp, and
 * the theme's track and thumb (switchStyle) at the end, measured, placed and drawn as Switch measures, places and
 * draws them; a tap anywhere on it turns it over, and the thumb slides to its new place; a finger on the thumb drags it
 * (SwitchThumb).
 */

/** A switch is at least 48dp high (setMinHeight), its text centred in it. */
private const val SWITCH_MIN_DP = 48
private const val SWITCH_SP = 14
private const val HALF = 0.5f

/**
 * A switch saying [label] (translated) in [ink], on when [checked]; a tap, or its thumb dragged over, tells [change]
 * the other state. A screen reader hears it as a switch.
 */
@Composable
fun KitSwitch(label: String, checked: Boolean, ink: Int, change: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val parts = remember(context) { SwitchParts(context.theme) }
    DisposableEffect(parts) { onDispose(parts.drawn::release) }
    SideEffect { parts.drawn.show(KitThemeDrawables.state(checked)) }
    val scope = rememberCoroutineScope()
    val thumb = remember(parts) {
        SwitchThumb(parts, scope, checked, ViewConfiguration.get(context).scaledMinimumFlingVelocity)
    }
    val direction = LocalLayoutDirection.current
    SideEffect { thumb.update(checked, change, direction) }
    LaunchedEffect(checked) { thumb.slide(checked) }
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
            // Inside the tap, so a drag of the thumb is seen first and is not taken for a tap.
            .pointerInput(thumb) { awaitEachGesture { dragThumb(thumb) } }
            .drawWithContent {
                drawContent()
                // Read here, so each frame of the thumb's change draws the switch again.
                parts.drawn.tick
                val at = parts.place(size.width.toInt(), size.height.toInt(), thumb.at, layoutDirection)
                drawIntoCanvas { at.draw(it.nativeCanvas) }
            },
    ) { measurables, constraints ->
        val beside = parts.padding(said.isNotEmpty())
        val room = if (constraints.hasBoundedWidth) max(0, constraints.maxWidth - beside) else Constraints.Infinity
        val text = measurables[0].measure(Constraints(maxWidth = room))
        // As wide as its text and switch, or as wide as it is told to be (a Switch measured «at most» or «exactly»).
        val width = constraints.constrainWidth(text.width + beside)
        val height = constraints.constrainHeight(maxOf(text.height, least.roundToPx(), parts.height))
        val round = measurables[1].measure(Constraints.fixed(parts.thumbSize.width, parts.thumbSize.height))
        layout(width, height) {
            text.placeRelative(0, (height - text.height) / 2)
            // Read as the thumb is placed, so its slide places it again without measuring the switch anew.
            val at = parts.place(width, height, thumb.at, layoutDirection)
            round.place(at.thumb.left, at.thumb.top)
        }
    }
}

/**
 * The theme's switch (switchStyle): a copy of its track and thumb for this switch, their padding and the thumb's
 * optical insets, and the room they take, as Switch works them out. The thumb's change from off to on runs as the
 * drawable runs it, frame by frame ([drawn]).
 */
internal class SwitchParts(theme: Resources.Theme) {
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

    /** How far, in pixels, the thumb goes from off to on (Switch.getThumbScrollRange). */
    val range: Int

    val drawn: KitThemeDrawables

    init {
        val style = theme.obtainStyledAttributes(null, ATTRIBUTES, android.R.attr.switchStyle, 0)
        thumb = requireNotNull(style.getDrawable(ATTRIBUTES.indexOf(android.R.attr.thumb))).mutate()
        track = requireNotNull(style.getDrawable(ATTRIBUTES.indexOf(android.R.attr.track))).mutate()
        minWidth = style.getDimensionPixelSize(ATTRIBUTES.indexOf(android.R.attr.switchMinWidth), 0)
        gap = style.getDimensionPixelSize(ATTRIBUTES.indexOf(android.R.attr.switchPadding), 0)
        style.recycle()
        drawn = KitThemeDrawables(thumb, track)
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
        range = width - thumbWidth - trackPadding.left - trackPadding.right - insets.left - insets.right
    }

    /** The room the switch takes beside the text, and the gap before it when there is text (compound padding). */
    fun padding(text: Boolean) = width + if (text) gap else 0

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
        val offset = ((if (rtl) 1 - place else place) * range + HALF).toInt()
        val trackBounds = Rect(
            left + max(0, insets.left - trackPadding.left),
            top + max(0, insets.top - trackPadding.top),
            right - max(0, insets.right - trackPadding.right),
            bottom - max(0, insets.bottom - trackPadding.bottom),
        )
        val thumbStart = left + offset + trackPadding.left
        val thumbEnd = thumbStart + thumbWidth + thumbPadding.right
        return Placed(trackBounds, Rect(thumbStart - thumbPadding.left, top, thumbEnd, bottom), left + offset)
    }

    /**
     * Where the track and the thumb are drawn, and where the thumb is on the switch's way ([way]: where the switch
     * starts, and as far again as the thumb has gone along it).
     */
    inner class Placed(private val trackAt: Rect, val thumb: Rect, private val way: Int) {
        /**
         * Whether a finger at ([x], [y]) is on the thumb, as Switch.hitThumb finds it: [slop] round it, but not past
         * its end, and from the switch's top to its bottom.
         */
        fun hits(x: Float, y: Float, slop: Float) =
            x > way - slop && x < way + thumbSize.width && y > thumb.top - slop && y < thumb.bottom + slop

        fun draw(canvas: android.graphics.Canvas) {
            track.bounds = trackAt
            this@SwitchParts.thumb.bounds = thumb
            track.draw(canvas)
            this@SwitchParts.thumb.draw(canvas)
        }
    }

    private companion object {
        /** What the switch style gives, in the order the platform asks for them (by their numbers). */
        val ATTRIBUTES = intArrayOf(
            android.R.attr.thumb,
            android.R.attr.track,
            android.R.attr.switchMinWidth,
            android.R.attr.switchPadding,
        ).sortedArray()
    }
}

/** A switch for a dialog's form ([KitSwitch]), as [KitToggleView] holds it. */
@SuppressLint("ViewConstructor")
class KitSwitchView(context: Context, label: String, ink: Int) : KitToggleView(context, label, ink) {
    @Composable
    override fun Content() = KitSwitch(label, isChecked, ink, { isChecked = it })
}
