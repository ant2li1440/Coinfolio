package com.coinfolio.portfolio.ui.kit

import android.util.TypedValue.COMPLEX_UNIT_SP
import android.util.TypedValue.applyDimension
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt

/* TextView's text size and extra space between the lines of a text, for texts moved from Views to Compose. */

/** ViewKit.text's [sp], in pixels as TextView works them out (TypedValue.applyDimension), as Compose's size. */
@Composable
fun kitViewSize(sp: Int): TextUnit {
    val metrics = LocalContext.current.resources.displayMetrics
    return with(LocalDensity.current) { applyDimension(COMPLEX_UNIT_SP, sp.toFloat(), metrics).toSp() }
}

/**
 * A size of [sp] that a TextView takes from a style or theme, in whole pixels as it reads them there
 * (TypedArray.getDimensionPixelSize: rounded half up), as Compose's size.
 */
@Composable
fun kitStyleSize(sp: Int): TextUnit {
    val metrics = LocalContext.current.resources.displayMetrics
    val pixels = (applyDimension(COMPLEX_UNIT_SP, sp.toFloat(), metrics) + HALF).toInt()
    return with(LocalDensity.current) { pixels.toSp() }
}

/**
 * [style] with TextView's setLineSpacing(extra, 1): every line [extra] (whole pixels) taller, the
 * space under the line and none under the last.
 */
@Composable
fun kitLineSpaced(style: TextStyle, extra: Dp): TextStyle {
    val density = LocalDensity.current
    return kitLines(style) { (extra.value * density.density).roundToInt() }
}

/**
 * [style] with TextView's setLineSpacing(0, [multiplier]): every line taller by its height times the multiplier
 * less one, rounded to whole pixels as StaticLayout rounds it, the space under the line and none under the last.
 */
@Composable
fun kitLineScaled(style: TextStyle, multiplier: Float): TextStyle =
    kitLines(style) { natural -> (natural * (multiplier - 1) + HALF).toInt() }

/**
 * [style] with every line but the last [added] pixels taller, given the line's natural height in pixels.
 *
 * The height is given as a share of the type's size (em), not in sp: with the system's type much larger the
 * type grows less than linearly, and Compose then reads a line height in sp as that share of the sp size,
 * which made the lines here about half as far apart again as they should be.
 */
@Composable
private fun kitLines(style: TextStyle, added: (Int) -> Int): TextStyle {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(style, density) {
        val natural = measurer.measure("Ag", style).size.height
        val size = with(density) { style.fontSize.toPx() }
        style.copy(
            lineHeight = ((natural + added(natural)) / size).em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.LastLineBottom),
        )
    }
}

/** StaticLayout rounds the added space half up. */
private const val HALF = 0.5f
