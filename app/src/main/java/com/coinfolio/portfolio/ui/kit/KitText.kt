package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * ViewKit's text and rules for pages moved from Views to Compose, so they keep their look: the same
 * type, translation, spacing and hairline as the View version.
 */

/** Sizes from here up are figures and headings in Cormorant, drawn a quarter larger (ViewKit.applyType). */
private const val DISPLAY_FROM = 20f
private const val DISPLAY_SCALE = 1.25f

/** The light theme's secondary text, darker than the palette's so it clears 4.5:1 (ViewKit.setPalette). */
private const val LIGHT_MUTED = 0xff5f6880

/** A hairline is three quarters of a whole dp. */
private const val HAIRLINE_QUARTERS = 3
private const val QUARTERS = 4

/** ViewKit.setPalette's secondary text colour for [dark] and the palette's own [muted]. */
fun kitMuted(dark: Boolean, muted: Int): Int = if (dark) muted else LIGHT_MUTED.toInt()

/** The type ViewKit.text gave a [size] (the View's sp): Cormorant from 20 up, Manrope with tabular figures below. */
fun kitType(size: TextUnit, bold: Boolean = false): TextStyle =
    if (size.value >= DISPLAY_FROM) {
        val weight = if (bold) FontWeight.SemiBold else FontWeight.Medium
        VogueType.figure((size.value * DISPLAY_SCALE).roundToInt().sp, weight)
            .copy(letterSpacing = (-0.01).em, lineBreak = TEXT_VIEW_BREAKS)
    } else {
        VogueType.text(size, if (bold) FontWeight.SemiBold else FontWeight.Normal).copy(lineBreak = TEXT_VIEW_BREAKS)
    }

/** TextView's line breaking: the whole paragraph is balanced (BREAK_STRATEGY_HIGH_QUALITY), not filled greedily. */
private val TEXT_VIEW_BREAKS = LineBreak(
    strategy = LineBreak.Strategy.HighQuality,
    strictness = LineBreak.Strictness.Default,
    wordBreak = LineBreak.WordBreak.Default,
)

/**
 * Gravity.CENTER_VERTICAL: an odd pixel of free space goes below, where Compose's CenterVertically
 * would put it above and move the row's text a pixel down.
 */
val KitCenterVertically = Alignment.Vertical { size, space -> (space - size) / 2 }

/**
 * A text as LocalizedTextView showed it: translated on the way to the screen, as wide as its column
 * (a TextView in a vertical LinearLayout) and cut at its edges like a TextView, so a letter's
 * overhang does not spill a pixel past them.
 */
@Composable
fun KitLabel(value: String, style: TextStyle, color: Int, modifier: Modifier = Modifier, align: TextAlign? = null) {
    val text = I18n.tr(value) ?: value
    Text(text, Modifier.clipToBounds().then(modifier).fillMaxWidth(), Color(color), textAlign = align, style = style)
}

/**
 * What a screen reader says for [value] (a content description): translated, as I18n.translateTree
 * translated a View's description when the screen was drawn. Compose descriptions do not pass through it.
 */
fun kitSpoken(value: String): String = I18n.tr(value) ?: value

/** A text with 5dp above and below (ViewKit.addText). */
@Composable
fun KitSpaced(value: String, size: TextUnit, color: Int) =
    KitLabel(value, kitType(size), color, Modifier.padding(vertical = 5.dp))

private val OVERLINE = kitType(10.sp, bold = true).copy(letterSpacing = 0.16.em)

/**
 * Small spaced capitals above a section (ViewKit.overline), as wide as their column; or, [wrapped], only
 * as wide as their text, as a wrap_content TextView is: the text's width rounded up to a whole pixel.
 * (Compose would make a spaced text half a pixel wider first, so an overline at the end of a row would
 * start a pixel further left than the View did.) [modifier] goes round the text (its padding); [align]
 * places it in its width.
 */
@Composable
fun KitOverline(
    value: String,
    color: Int,
    modifier: Modifier = Modifier,
    wrapped: Boolean = false,
    align: TextAlign? = null,
) {
    // Translated first, as ViewKit.overline did; KitLabel's own translation then leaves the capitals.
    val text = (I18n.tr(value) ?: value).uppercase(Locale("ru"))
    if (wrapped) {
        val measurer = rememberTextMeasurer()
        val shown = I18n.tr(text) ?: text
        val pixels = remember(shown, measurer) { ceil(measurer.measure(shown, OVERLINE).getLineRight(0)).toInt() }
        KitLabel(text, OVERLINE, color, modifier.width(with(LocalDensity.current) { pixels.toDp() }), align)
    } else {
        KitLabel(text, OVERLINE, color, modifier, align)
    }
}

/** A thin full-width rule (ViewKit.hairline): three quarters of a whole dp in pixels, at least one. */
@Composable
fun KitHairline(line: Int) {
    val density = LocalDensity.current
    val pixels = max(1, density.density.roundToInt() * HAIRLINE_QUARTERS / QUARTERS)
    Box(Modifier.fillMaxWidth().height(with(density) { pixels.toDp() }).background(Color(line)))
}

/** [dp] rounded to whole pixels as ViewKit.dp did, at least one pixel. */
@Composable
fun kitPixels(dp: Int): Dp = with(LocalDensity.current) { max(1, (dp * density).roundToInt()).toDp() }

/**
 * [style] with TextView's setLineSpacing(extra, 1): every line [extra] (whole pixels) taller, the
 * space under the line and none under the last.
 */
@Composable
fun kitLineSpaced(style: TextStyle, extra: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(style, density) {
        val natural = measurer.measure("Ag", style).size.height
        val added = (extra.value * density.density).roundToInt()
        style.copy(
            lineHeight = with(density) { (natural + added).toSp() },
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.LastLineBottom),
        )
    }
}
