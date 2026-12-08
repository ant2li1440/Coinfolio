package com.coinfolio.portfolio.ui.kit

import android.util.TypedValue.COMPLEX_UNIT_SP
import android.util.TypedValue.applyDimension
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import kotlin.math.floor
import kotlin.math.roundToInt

/* TextView's uniform auto-size, for texts moved from Views to Compose. */

/**
 * The size TextView's uniform auto-size (setAutoSizeTextTypeUniformWithConfiguration([smallest], [largest], 1, SP))
 * gives [text] in [style] on one line in [room] (its width, and its height when bounded): of its steps, [smallest]
 * sp and a sp more each up to [largest], each rounded to whole pixels, the largest at which the text is not broken
 * and its line is no taller than the room; the smallest when none is.
 */
@Composable
fun kitFittedSize(text: String, style: TextStyle, smallest: Int, largest: Int, room: Constraints): TextUnit =
    kitAutoSize(text, style, smallest..largest, room) { it.lineCount == 1 && it.size.height <= room.maxHeight }

/**
 * Of the steps of TextView's uniform auto-size, the first of [sizes] in sp and a sp more each up to its last, each
 * rounded to whole pixels, the largest at which [text] in [style], laid out as wide as [room], [fits]; the smallest
 * when it fits at none. What [fits] says goes by the layout and [room] alone: it is remembered with them.
 */
@Composable
fun kitAutoSize(
    text: String,
    style: TextStyle,
    sizes: IntRange,
    room: Constraints,
    fits: (TextLayoutResult) -> Boolean,
): TextUnit {
    val density = LocalDensity.current
    val metrics = LocalContext.current.resources.displayMetrics
    val measurer = rememberTextMeasurer()
    return remember(text, style, sizes, room, density, measurer) {
        // In pixels, as TextView works them out: TypedValue.applyDimension of the smallest, the largest and a sp,
        // then each step rounded. Not Compose's sp: with the system's type made larger, Compose grows large type
        // less than small type on every Android, the platform only from Android 14.
        val (from, to, step) = listOf(sizes.first, sizes.last, 1).map {
            applyDimension(COMPLEX_UNIT_SP, it.toFloat(), metrics)
        }
        val count = floor((to - from) / step).toInt() + 1
        val steps = List(count) { (from + it * step).roundToInt() }.distinct()
        val fitsAt = { pixels: Int ->
            val sized = style.copy(fontSize = with(density) { pixels.toSp() })
            fits(measurer.measure(text, sized, constraints = Constraints(maxWidth = room.maxWidth)))
        }
        with(density) { (steps.lastOrNull(fitsAt) ?: steps.first()).toSp() }
    }
}
