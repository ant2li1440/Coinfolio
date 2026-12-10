@file:JvmName("KitPages")

package com.coinfolio.portfolio.ui.kit

import android.animation.TimeInterpolator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import kotlin.math.roundToInt

/** The tag of each part of a page drawn as one Compose view (Modifier.testTag), for tests to find the parts. */
const val PAGE_PART_TAG = "page.part"

/** A part of a page, drawn by Compose: what one View of the page's column was. */
interface PagePart {
    @Composable
    fun Content()
}

/**
 * A page drawn by Compose whose first part (its top row) can be revealed apart as the page comes on screen, as
 * AuroraMotion revealed the first View of a column.
 */
interface RevealsTop : Settles {
    /** How high the first part is, in pixels; 0 until it is laid out. */
    val firstHeight: Int

    /** The first part fades in from [alpha] over [millis] ms, eased as [easing] eases a View's animation. */
    fun reveal(alpha: Float, millis: Int, easing: TimeInterpolator)
}

/**
 * The first part of a page and its reveal, kept by what draws the page ([PageParts]): told from outside Compose,
 * run inside it ([Motion]).
 */
class PageTop {
    /** How high the first part is, in pixels; 0 until it is laid out. */
    var height = 0
        internal set

    /** How opaque the first part is: set at once when a reveal starts, so the page's first frame draws it so. */
    private val alpha = mutableFloatStateOf(1f)

    /** The last reveal asked for: the first part fades to opaque over its time, or (no easing) is at rest. */
    private val reveals = mutableStateOf(Reveal(0, 0, null))

    /** The first part fades in from [alpha] over [millis] ms, eased as [easing] eases a View's animation. */
    fun reveal(alpha: Float, millis: Int, easing: TimeInterpolator) = ask(alpha, millis, easing)

    /** The first part is put at rest at once, opaque. */
    fun settle() = ask(1f, 0, null)

    /** Told from outside Compose: written in a snapshot of its own and applied at once (see SyncLine). */
    private fun ask(alpha: Float, millis: Int, easing: TimeInterpolator?) {
        Snapshot.withMutableSnapshot {
            this.alpha.floatValue = alpha
            reveals.value = Reveal(reveals.value.count + 1, millis, easing)
        }
    }

    /** Runs the reveal asked for last, where the page is composed. */
    @Composable
    fun Motion() {
        val reveal by reveals
        LaunchedEffect(reveal) {
            val easing = reveal.easing ?: return@LaunchedEffect
            val spec = tween<Float>(reveal.millis, easing = Easing { easing.getInterpolation(it) })
            animate(alpha.floatValue, 1f, animationSpec = spec) { value, _ -> alpha.floatValue = value }
        }
    }

    /** How opaque the first part is drawn: as its reveal has it. */
    internal val opacity: Float get() = alpha.floatValue

    private class Reveal(val count: Int, val millis: Int, val easing: TimeInterpolator?)
}

/**
 * A page's [parts] one under another, each measured as a View of the column was: exactly as wide as the column, as
 * high as it needs. The first is drawn as [top] reveals it.
 */
@Composable
fun PageParts(parts: List<PagePart>, top: PageTop, modifier: Modifier = Modifier) {
    Column(modifier) {
        parts.forEachIndexed { index, part ->
            // The first part is drawn as opaque as its reveal has it, telling how high it is.
            val first = if (index == 0) {
                Modifier.graphicsLayer { alpha = top.opacity }.onSizeChanged { top.height = it.height }
            } else {
                Modifier
            }
            // A View of the column was exactly as wide as the column.
            Box(Modifier.fillMaxWidth().testTag(PAGE_PART_TAG).then(first), propagateMinConstraints = true) {
                part.Content()
            }
        }
    }
}

/**
 * A page drawn as one Compose view: its [parts] one under another, as wide as the page, with the column's [padding]
 * (in pixels) round them, scrolled by [scroll]. The frame keeps [scroll] while the page stays, so a page drawn again
 * stays where it was. Each part is measured as a View of the column was ([PageParts]).
 *
 * As the page comes on screen its first part (the page's top row) can be revealed apart, as AuroraMotion revealed
 * the first View of the column: [reveal].
 */
@SuppressLint("ViewConstructor")
class PageColumnView(
    context: Context,
    val parts: List<PagePart>,
    private val padding: Rect,
    private val scroll: ScrollState,
) : AbstractComposeView(context), RevealsTop {
    private val top = PageTop()

    override val firstHeight: Int get() = top.height

    override fun reveal(alpha: Float, millis: Int, easing: TimeInterpolator) = top.reveal(alpha, millis, easing)

    override fun settle() = top.settle()

    @Composable
    override fun Content() {
        top.Motion()
        PageParts(parts, top, Modifier.fillMaxWidth().verticalScroll(scroll).padding(paddingOf(padding)))
    }
}

/** A View's [padding] (in pixels) as Compose's, to stand round what it pads as the View's did. */
@Composable
fun paddingOf(padding: Rect): PaddingValues = with(LocalDensity.current) {
    PaddingValues(padding.left.toDp(), padding.top.toDp(), padding.right.toDp(), padding.bottom.toDp())
}

/**
 * [part] [top] dp under what is over it and [bottom] dp over what is under it, as a View of the column with those
 * margins was: each margin a whole number of pixels, as ViewKit.dp rounds it.
 */
fun spaced(part: PagePart, top: Int, bottom: Int): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val margins = with(LocalDensity.current) {
            val pixels = { dp: Int -> (dp * density).roundToInt().toDp() }
            Modifier.padding(top = pixels(top), bottom = pixels(bottom))
        }
        Box(margins, propagateMinConstraints = true) { part.Content() }
    }
}
