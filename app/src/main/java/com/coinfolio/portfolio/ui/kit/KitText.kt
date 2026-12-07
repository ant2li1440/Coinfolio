package com.coinfolio.portfolio.ui.kit

import android.util.TypedValue.COMPLEX_UNIT_SP
import android.util.TypedValue.applyDimension
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueType
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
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

/** A text with 5dp above and below (ViewKit.addText), semi-bold when [bold]. */
@Composable
fun KitSpaced(value: String, size: TextUnit, color: Int, bold: Boolean = false) =
    KitLabel(value, kitType(size, bold), color, Modifier.padding(vertical = 5.dp))

private const val OVERLINE_SP = 10
private val OVERLINE = kitType(OVERLINE_SP.sp, bold = true).copy(letterSpacing = 0.16.em)

/** ViewKit.overline's type: 10sp semi-bold spaced capitals, for an overline drawn other than by KitOverline. */
val KitOverlineType: TextStyle = OVERLINE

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

/**
 * An overline on one line that shrinks to fit, as a TextView with uniform auto-size from [smallest] sp up to its
 * 10sp: the text at the size chosen (kitFittedSize), centred in the height its line has at 10sp (the TextView kept
 * the height it measured before shrinking its text), and only its first line when even [smallest] is too large.
 */
@Composable
fun KitFittedOverline(value: String, color: Int, smallest: Int, align: TextAlign? = null) {
    val text = (I18n.tr(value) ?: value).uppercase(Locale("ru"))
    val shown = I18n.tr(text) ?: text
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val size = kitFittedSize(shown, OVERLINE, smallest, OVERLINE_SP, Constraints(maxWidth = width))
        val full = remember(shown, width, measurer) {
            measurer.measure(shown, OVERLINE, maxLines = 1, constraints = Constraints(maxWidth = width)).size.height
        }
        val height = with(LocalDensity.current) { full.toDp() }
        Row(Modifier.fillMaxWidth().height(height), verticalAlignment = KitCenterVertically) {
            // KitLabel's text, cut after its first line as the TextView's single line was.
            val style = OVERLINE.copy(fontSize = size)
            val cut = Modifier.clipToBounds().fillMaxWidth()
            Text(shown, cut, Color(color), textAlign = align, maxLines = 1, style = style)
        }
    }
}

/**
 * The size TextView's uniform auto-size (setAutoSizeTextTypeUniformWithConfiguration([smallest], [largest], 1, SP))
 * gives [text] in [style] on one line in [room] (its width, and its height when bounded): of its steps, [smallest]
 * sp and a sp more each up to [largest], each rounded to whole pixels, the largest at which the text is not broken
 * and its line is no taller than the room; the smallest when none is.
 */
@Composable
fun kitFittedSize(text: String, style: TextStyle, smallest: Int, largest: Int, room: Constraints): TextUnit {
    val density = LocalDensity.current
    val metrics = LocalContext.current.resources.displayMetrics
    val measurer = rememberTextMeasurer()
    return remember(text, style, smallest, largest, room, density, measurer) {
        // In pixels, as TextView works them out: TypedValue.applyDimension of the smallest, the largest and a sp,
        // then each step rounded. Not Compose's sp: with the system's type made larger, Compose grows large type
        // less than small type on every Android, the platform only from Android 14.
        val (from, to, step) = listOf(smallest, largest, 1).map {
            applyDimension(COMPLEX_UNIT_SP, it.toFloat(), metrics)
        }
        val count = floor((to - from) / step).toInt() + 1
        val steps = List(count) { (from + it * step).roundToInt() }.distinct()
        val fits = { pixels: Int ->
            val sized = style.copy(fontSize = with(density) { pixels.toSp() })
            val laid = measurer.measure(text, sized, constraints = Constraints(maxWidth = room.maxWidth))
            laid.lineCount == 1 && laid.size.height <= room.maxHeight
        }
        with(density) { (steps.lastOrNull(fits) ?: steps.first()).toSp() }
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
