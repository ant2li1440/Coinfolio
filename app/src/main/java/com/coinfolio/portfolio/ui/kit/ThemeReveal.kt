package com.coinfolio.portfolio.ui.kit

import android.animation.TimeInterpolator
import android.graphics.Bitmap
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlin.math.hypot
import kotlin.math.max

/**
 * A change of theme spreading over the page's view: the screen as it was before the change drawn over all of the view,
 * with a hole in it, a circle growing from a point (the sun/moon button) until it is past the farthest corner; then
 * the old screen is gone. Told from outside Compose, run and drawn where the page's view is composed ([Motion],
 * [over]), as [PageSlide] is.
 */
class ThemeReveal {
    /** A reveal started: the old screen's [shot], the circle's middle, and how long it grows and how. */
    private class Run(val shot: Bitmap, val x: Float, val y: Float, val millis: Int, val easing: TimeInterpolator) {
        val image = shot.asImageBitmap()
    }

    private val run = mutableStateOf<Run?>(null)

    /** How far the hole has grown, from none (0) to past the farthest corner of the view (1). */
    private val grown = mutableFloatStateOf(0f)

    /**
     * Draws [shot] (the screen before the change, as large as the view) over the view, with a hole from ([x], [y])
     * growing until it is past the view's farthest corner over [millis] ms as [easing] eases it; then [shot] is let
     * go. A reveal still running ends first.
     */
    fun start(shot: Bitmap, x: Float, y: Float, millis: Int, easing: TimeInterpolator) {
        finish()
        Snapshot.withMutableSnapshot {
            grown.floatValue = 0f
            run.value = Run(shot, x, y, millis, easing)
        }
    }

    /** The old screen is gone at once and its shot let go; nothing when none is drawn. */
    fun finish() {
        val ended = run.value ?: return
        Snapshot.withMutableSnapshot { run.value = null }
        // Not drawn any more: the next frame draws the view without it.
        ended.shot.recycle()
    }

    /** The old screen is still drawn over the view. */
    val running: Boolean get() = run.value != null

    /** Runs the reveal started last, where the view is composed: the hole grows, then the old screen is gone. */
    @Composable
    fun Motion() {
        val now = run.value ?: return
        LaunchedEffect(now) {
            animate(0f, 1f, animationSpec = tween(now.millis, easing = easingOf(now.easing))) { value, _ ->
                if (run.value === now) grown.floatValue = value
            }
            if (run.value === now) finish()
        }
    }

    /**
     * Draws the old screen, with its hole, over what the view draws: read as it is drawn, so a growing hole draws
     * again, not composes.
     */
    val over: Modifier = Modifier.drawWithContent {
        drawContent()
        val now = run.value ?: return@drawWithContent
        val far = hypot(max(now.x, size.width - now.x), max(now.y, size.height - now.y))
        val hole = Path().apply { addOval(Rect(Offset(now.x, now.y), grown.floatValue * far)) }
        clipPath(hole, ClipOp.Difference) { drawImage(now.image) }
    }
}
