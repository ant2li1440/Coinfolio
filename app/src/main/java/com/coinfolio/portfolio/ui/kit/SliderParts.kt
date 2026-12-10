package com.coinfolio.portfolio.ui.kit

import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The levels a drawable shows its share by (ProgressBar's MAX_LEVEL), and ProgressBar's own most height, in px. */
private const val LEVELS = 10_000
private const val MOST_HEIGHT_PX = 48
private const val HALF = 0.5f

/**
 * The theme's seek bar (seekBarStyle), as AbsSeekBar reads it: a copy of its track and thumb for one slider, its
 * padding, the thumb's offset, whether the track is cut round the thumb and drawn mirrored right to left, and the
 * most the track is high. Their change when pressed runs as the drawables run it, frame by frame ([drawn]).
 */
internal class SliderParts(theme: Resources.Theme) {
    private val track: Drawable
    private val thumb: Drawable

    /** The track's part that shows the value by its level (the layer android.R.id.progress), or the whole track. */
    private val progress: Drawable
    private val thumbOffset: Int
    private val split: Boolean
    private val mirror: Boolean
    private val mostHeight: Int
    private val padding = Rect()
    private val startPadding: Int?
    private val endPadding: Int?

    /** How far the ripple of the theme's background spreads, in pixels, or -1 when it is the ripple's own. */
    val radius: Int
    val drawn: KitThemeDrawables

    init {
        val style = theme.obtainStyledAttributes(null, ATTRIBUTES, android.R.attr.seekBarStyle, 0)
        track = requireNotNull(style.getDrawable(at(android.R.attr.progressDrawable))).mutate()
        thumb = requireNotNull(style.getDrawable(at(android.R.attr.thumb))).mutate()
        thumbOffset = style.getDimensionPixelOffset(at(android.R.attr.thumbOffset), thumb.intrinsicWidth / 2)
        split = style.getBoolean(at(android.R.attr.splitTrack), false)
        mirror = style.getBoolean(at(android.R.attr.mirrorForRtl), false)
        // ProgressBar's own 48px, or the track's least height when more; the style's when it has one.
        mostHeight = style.getDimensionPixelSize(at(android.R.attr.maxHeight), max(MOST_HEIGHT_PX, track.minimumHeight))
        val all = style.size(android.R.attr.padding)
        padding.set(
            all ?: style.size(android.R.attr.paddingLeft) ?: 0,
            all ?: style.size(android.R.attr.paddingTop) ?: 0,
            all ?: style.size(android.R.attr.paddingRight) ?: 0,
            all ?: style.size(android.R.attr.paddingBottom) ?: 0,
        )
        startPadding = if (all == null) style.size(android.R.attr.paddingStart) else null
        endPadding = if (all == null) style.size(android.R.attr.paddingEnd) else null
        radius = (style.getDrawable(at(android.R.attr.background)) as? RippleDrawable)?.radius ?: -1
        style.recycle()
        progress = (track as? LayerDrawable)?.findDrawableByLayerId(android.R.id.progress) ?: track
        drawn = KitThemeDrawables(track, thumb)
    }

    /** The value a finger at [x] in a slider [width] pixels wide sets, of 0 to [most], as AbsSeekBar tracks it. */
    fun valueAt(x: Int, width: Int, most: Int, rtl: Boolean): Int {
        val (left, right) = sides(rtl)
        val room = width - left - right
        val mirrored = rtl && mirror
        val share = when {
            x < left -> if (mirrored) 1f else 0f
            x > width - right -> if (mirrored) 0f else 1f
            mirrored -> (room - x + left) / room.toFloat()
            else -> (x - left) / room.toFloat()
        }
        return (share * most).roundToInt()
    }

    /** The left and right padding, the start and end ones set by direction, as a View resolves them. */
    private fun sides(rtl: Boolean): Pair<Int, Int> {
        val start = startPadding ?: if (rtl) padding.right else padding.left
        val end = endPadding ?: if (rtl) padding.left else padding.right
        return if (rtl) end to start else start to end
    }

    /**
     * The track and thumb set in a slider [width] by [height] pixels at [share] (0 to 1) of its range: the taller
     * of the two centred and the other centred on it, the track at most [mostHeight] high, as AbsSeekBar sets them.
     */
    fun place(width: Int, height: Int, share: Float, rtl: Boolean): Placed {
        val (left, right) = sides(rtl)
        val room = height - padding.top - padding.bottom
        val trackHeight = min(mostHeight, room)
        val thumbHeight = thumb.intrinsicHeight
        val thumbTop: Int
        val trackTop: Int
        if (thumbHeight > trackHeight) {
            thumbTop = (room - thumbHeight) / 2
            trackTop = thumbTop + (thumbHeight - trackHeight) / 2
        } else {
            trackTop = (room - trackHeight) / 2
            thumbTop = trackTop + (trackHeight - thumbHeight) / 2
        }
        val available = width - left - right - thumb.intrinsicWidth + thumbOffset * 2
        val along = (share * available + HALF).toInt()
        val thumbLeft = if (rtl && mirror) available - along else along
        return Placed(
            Rect(0, trackTop, width - right - left, trackTop + trackHeight),
            Rect(thumbLeft, thumbTop, thumbLeft + thumb.intrinsicWidth, thumbTop + thumbHeight),
            (share * LEVELS).toInt(),
            if (rtl && mirror) width - right else left,
            left,
            rtl && mirror,
        )
    }

    /**
     * Where the track and the thumb are drawn and the level the track shows, as AbsSeekBar draws them: the track from
     * [trackFrom] (mirrored when [mirrored]), cut round the thumb inside its optical insets when the style says so;
     * the thumb from [left] less its offset. [ripple] is where the thumb is in the slider, the ripple round it.
     */
    @Suppress("LongParameterList") // each is a thing AbsSeekBar draws by, worked out together by place
    inner class Placed(
        private val trackAt: Rect,
        private val thumbAt: Rect,
        private val level: Int,
        private val trackFrom: Int,
        left: Int,
        private val mirrored: Boolean,
    ) {
        private val thumbFrom = left - thumbOffset
        val ripple = Rect(thumbAt).apply { offset(thumbFrom, padding.top) }

        fun draw(canvas: Canvas) {
            track.bounds = trackAt
            thumb.bounds = thumbAt
            progress.level = level
            canvas.save()
            if (split) {
                // The thumb's insets are its state's: read as it is drawn, as AbsSeekBar reads them.
                val insets = opticalInsets(thumb)
                canvas.clipOutRect(ripple.left + insets.left, ripple.top, ripple.right - insets.right, ripple.bottom)
            }
            canvas.translate(trackFrom.toFloat(), padding.top.toFloat())
            if (mirrored) canvas.scale(-1f, 1f)
            track.draw(canvas)
            canvas.restore()
            canvas.save()
            canvas.translate(thumbFrom.toFloat(), padding.top.toFloat())
            thumb.draw(canvas)
            canvas.restore()
        }
    }

    private companion object {
        /** What the seek bar style gives, in the order the platform asks for them (by their numbers). */
        val ATTRIBUTES = intArrayOf(
            android.R.attr.thumb,
            android.R.attr.progressDrawable,
            android.R.attr.thumbOffset,
            android.R.attr.splitTrack,
            android.R.attr.mirrorForRtl,
            android.R.attr.maxHeight,
            android.R.attr.background,
            android.R.attr.padding,
            android.R.attr.paddingLeft,
            android.R.attr.paddingTop,
            android.R.attr.paddingRight,
            android.R.attr.paddingBottom,
            android.R.attr.paddingStart,
            android.R.attr.paddingEnd,
        ).sortedArray()

        fun at(attribute: Int) = ATTRIBUTES.indexOf(attribute)

        /** The size the style gives [attribute], in pixels, or null when it gives none. */
        fun TypedArray.size(attribute: Int): Int? =
            if (hasValue(at(attribute))) getDimensionPixelSize(at(attribute), 0) else null

        /**
         * [drawable]'s optical insets: Android 10 tells them; before it AbsSeekBar read them by a method of its own,
         * asked here by name, and with none there are none.
         */
        fun opticalInsets(drawable: Drawable): Rect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return drawable.opticalInsets.let { Rect(it.left, it.top, it.right, it.bottom) }
            }
            return runCatching {
                val insets = Drawable::class.java.getMethod("getOpticalInsets").invoke(drawable)
                fun side(name: String) = insets.javaClass.getField(name).getInt(insets)
                Rect(side("left"), side("top"), side("right"), side("bottom"))
            }.getOrDefault(Rect())
        }
    }
}
