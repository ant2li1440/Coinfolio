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

/** The tag of each part of a page drawn as one Compose view (Modifier.testTag), for tests to find the parts. */
const val PAGE_PART_TAG = "page.part"

/** A part of a page, drawn by Compose: what one View of the page's column was. */
interface PagePart {
    @Composable
    fun Content()
}

/**
 * A page drawn as one Compose view: its [parts] one under another, as wide as the page, with the column's [padding]
 * (in pixels) round them, scrolled by [scroll]. The frame keeps [scroll] while the page stays, so a page drawn again
 * stays where it was. Each part is measured as a View of the column was: exactly as wide as the column, as high as it
 * needs.
 *
 * As the page comes on screen its first part (the page's top row) can be revealed apart, as AuroraMotion revealed
 * the first View of the column: [reveal].
 */
@SuppressLint("ViewConstructor")
class PageColumnView(
    context: Context,
    private val parts: List<PagePart>,
    private val padding: Rect,
    private val scroll: ScrollState,
) : AbstractComposeView(context), Settles {
    /** How high the first part is, in pixels; 0 until it is laid out. */
    var firstHeight = 0
        private set

    /** How opaque the first part is: set at once when a reveal starts, so the page's first frame draws it so. */
    private val firstAlpha = mutableFloatStateOf(1f)

    /** The last reveal asked for: the first part fades to opaque over its time, or (no easing) is at rest. */
    private val reveals = mutableStateOf(Reveal(0, 0, null))

    /** The first part fades in from [alpha] over [millis] ms, eased as [easing] eases a View's animation. */
    fun reveal(alpha: Float, millis: Int, easing: TimeInterpolator) = ask(alpha, millis, easing)

    /** The first part is put at rest at once, opaque. */
    override fun settle() = ask(1f, 0, null)

    /** Told from outside Compose: written in a snapshot of its own and applied at once (see SyncLine). */
    private fun ask(alpha: Float, millis: Int, easing: TimeInterpolator?) {
        Snapshot.withMutableSnapshot {
            firstAlpha.floatValue = alpha
            reveals.value = Reveal(reveals.value.count + 1, millis, easing)
        }
    }

    @Composable
    override fun Content() {
        val reveal by reveals
        LaunchedEffect(reveal) {
            val easing = reveal.easing ?: return@LaunchedEffect
            val spec = tween<Float>(reveal.millis, easing = Easing { easing.getInterpolation(it) })
            animate(firstAlpha.floatValue, 1f, animationSpec = spec) { value, _ -> firstAlpha.floatValue = value }
        }
        val sides = with(LocalDensity.current) {
            Modifier.padding(padding.left.toDp(), padding.top.toDp(), padding.right.toDp(), padding.bottom.toDp())
        }
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).then(sides)) {
            parts.forEachIndexed { index, part ->
                val first = if (index == 0) {
                    Modifier.graphicsLayer { alpha = firstAlpha.floatValue }.onSizeChanged { firstHeight = it.height }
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

    private class Reveal(val count: Int, val millis: Int, val easing: TimeInterpolator?)
}
