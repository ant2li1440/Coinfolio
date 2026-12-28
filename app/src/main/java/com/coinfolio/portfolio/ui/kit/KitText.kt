package com.coinfolio.portfolio.ui.kit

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
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.VogueType
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * ViewKit's text and rules for pages moved from Views to Compose, so they keep their look: the same
 * type, spacing and hairline as the View version.
 */

/** Sizes from here up are figures and headings in Cormorant, drawn a quarter larger, as the View version drew them. */
private const val DISPLAY_FROM = 20f
private const val DISPLAY_SCALE = 1.25f

/** A hairline is three quarters of a whole dp. */
private const val HAIRLINE_QUARTERS = 3
private const val QUARTERS = 4

/** The sp at which ViewKit.text showed a text of [size]: a figure's or heading's (20 and up) a quarter larger. */
fun kitShownSp(size: Int): Int = if (size >= DISPLAY_FROM) (size * DISPLAY_SCALE).roundToInt() else size

/** ViewKit.setPalette's secondary text colour for [dark] and the palette's own [muted]. */
fun kitMuted(dark: Boolean, muted: Int): Int = if (dark) muted else VogueTheme.LIGHT_MUTED

/** The room between the letters of a heading in the figures' type, in ems: a little closer than the font sets them. */
internal const val FIGURE_SPACING = -0.01f

/** The type ViewKit.text gave a [size] (the View's sp): Cormorant from 20 up, Manrope with tabular figures below. */
fun kitType(size: TextUnit, bold: Boolean = false): TextStyle =
    if (size.value >= DISPLAY_FROM) {
        val weight = if (bold) FontWeight.SemiBold else FontWeight.Medium
        VogueType.figure((size.value * DISPLAY_SCALE).roundToInt().sp, weight)
            .copy(letterSpacing = spaced(FIGURE_SPACING.em), lineBreak = KitTextViewBreaks)
    } else {
        VogueType.text(size, if (bold) FontWeight.SemiBold else FontWeight.Normal).copy(lineBreak = KitTextViewBreaks)
    }

/** TextView's line breaking: the whole paragraph is balanced (BREAK_STRATEGY_HIGH_QUALITY), not filled greedily. */
internal val KitTextViewBreaks = LineBreak(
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
 * A text as the View version's TextView showed it: as wide as its column (a TextView in a vertical LinearLayout)
 * and cut at its edges like a TextView, so a letter's overhang does not spill a pixel past them.
 */
@Composable
fun KitLabel(value: String, style: TextStyle, color: Int, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(value, Modifier.clipToBounds().then(modifier).fillMaxWidth(), Color(color), textAlign = align, style = style)
}

/** A text with 5dp above and below, as a note in a column of Views had, semi-bold when [bold]. */
@Composable
fun KitSpaced(value: String, size: TextUnit, color: Int, bold: Boolean = false) =
    KitLabel(value, kitType(size, bold), color, Modifier.padding(vertical = 5.dp))

private const val OVERLINE_SP = 10

/** The least a fitted overline shrinks to, when even its own smallest size is too large. */
private const val FITTED_FLOOR_SP = 3
private val OVERLINE get() = kitType(OVERLINE_SP.sp, bold = true).copy(letterSpacing = spaced(0.16.em))

/** The overline's type: 10sp semi-bold spaced capitals, for an overline drawn other than by KitOverline. */
val KitOverlineType: TextStyle get() = OVERLINE

/**
 * Small spaced capitals above a section (as ViewKit.overline drew them), as wide as their column; or, [wrapped], only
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
    val text = value.uppercase(Texts.locale())
    if (wrapped) {
        val measurer = rememberTextMeasurer()
        val pixels = remember(text, measurer) { ceil(measurer.measure(text, OVERLINE).getLineRight(0)).toInt() }
        KitLabel(text, OVERLINE, color, modifier.width(with(LocalDensity.current) { pixels.toDp() }), align)
    } else {
        KitLabel(text, OVERLINE, color, modifier, align)
    }
}

/**
 * An overline on one line that shrinks to fit, as a TextView with uniform auto-size from [smallest] sp up to its
 * 10sp: the text at the size chosen (kitFittedSize), centred in the height its line has at 10sp (the TextView kept
 * the height it measured before shrinking its text). When even [smallest] is too large (the system's type made
 * much larger) it goes on shrinking down to 3sp, where the TextView showed only its first line: a word cut short.
 */
@Composable
fun KitFittedOverline(value: String, color: Int, smallest: Int, align: TextAlign? = null) {
    val text = value.uppercase(Texts.locale())
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val room = Constraints(maxWidth = width)
        val usual = kitFittedSize(text, OVERLINE, smallest, OVERLINE_SP, room)
        val whole = remember(text, usual, width, measurer) {
            measurer.measure(text, OVERLINE.copy(fontSize = usual), constraints = room).lineCount == 1
        }
        val size = if (whole) usual else kitFittedSize(text, OVERLINE, FITTED_FLOOR_SP, smallest, room)
        val full = remember(text, width, measurer) {
            measurer.measure(text, OVERLINE, maxLines = 1, constraints = Constraints(maxWidth = width)).size.height
        }
        val height = with(LocalDensity.current) { full.toDp() }
        Row(Modifier.fillMaxWidth().height(height), verticalAlignment = KitCenterVertically) {
            // KitLabel's text, cut after its first line as the TextView's single line was.
            val style = OVERLINE.copy(fontSize = size)
            val cut = Modifier.clipToBounds().fillMaxWidth()
            Text(text, cut, Color(color), textAlign = align, maxLines = 1, style = style)
        }
    }
}

/** A thin full-width rule (as ViewKit.hairline drew it): three quarters of a whole dp in pixels, at least one. */
@Composable
fun KitHairline(line: Int) {
    val density = LocalDensity.current
    val pixels = max(1, density.density.roundToInt() * HAIRLINE_QUARTERS / QUARTERS)
    Box(Modifier.fillMaxWidth().height(with(density) { pixels.toDp() }).background(Color(line)))
}

/** [dp] rounded to whole pixels as ViewKit.dp did, at least one pixel. */
@Composable
fun kitPixels(dp: Int): Dp = with(LocalDensity.current) { max(1, (dp * density).roundToInt()).toDp() }
