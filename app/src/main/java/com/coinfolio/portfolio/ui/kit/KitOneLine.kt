package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import kotlin.math.ceil

/** The least a one-line text, or a text of whole words, shrinks to. */
private const val ONE_LINE_SMALLEST_SP = 6

/**
 * [value] in [style] and [color] on one line, never broken: as it is when it fits the room [modifier] gives it; when
 * it does not (with the system's type made much larger), shrunk step by step until it does, down to 6sp, and only
 * then shortened with «…». For an amount, a percent or a ticker: broken in two it reads as two numbers. With [align]
 * the text fills that room and is placed in it as KitLabel places its text; without, it is as wide as its letters,
 * its parent places it and a letter reaching past its end (the leg of a «K») is drawn whole, as by a plain Text.
 */
@Composable
fun KitOneLine(value: String, style: TextStyle, color: Int, modifier: Modifier = Modifier, align: TextAlign? = null) {
    AsText(value, style, modifier, oneLine = true) {
        BoxWithConstraints {
            val room = Constraints(maxWidth = constraints.maxWidth)
            val measurer = rememberTextMeasurer()
            val fits = remember(value, style, room, measurer) {
                measurer.measure(value, style, constraints = room).lineCount == 1
            }
            val largest = style.fontSize.value.toInt()
            val size = if (fits) style.fontSize else kitFittedSize(value, style, ONE_LINE_SMALLEST_SP, largest, room)
            Text(
                value,
                if (align == null) Modifier else Modifier.clipToBounds().fillMaxWidth(),
                color = Color(color),
                textAlign = align,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = style.copy(fontSize = size),
            )
        }
    }
}

/**
 * [value] in [style] and [color] as KitLabel shows it, on as many lines as it takes, but broken only between its
 * words: when a word does not fit the room [modifier] gives it (with the system's type made much larger), the text
 * shrinks step by step until every word does, down to 6sp. For a label in a narrow column: «РЕАЛИЗОВАН / О» reads
 * as two words.
 */
@Composable
fun KitWholeWords(value: String, style: TextStyle, color: Int, modifier: Modifier = Modifier) {
    AsText(value, style, modifier, oneLine = false) {
        BoxWithConstraints {
            val room = Constraints(maxWidth = constraints.maxWidth)
            val measurer = rememberTextMeasurer()
            val whole = remember(value, style, room, measurer) {
                measurer.breaksBetweenWords(value, style, room.maxWidth)
            }
            val largest = style.fontSize.value.toInt()
            val size = if (whole) {
                style.fontSize
            } else {
                kitAutoSize(value, style, ONE_LINE_SMALLEST_SP..largest, room) { it.breaksBetweenWords() }
            }
            Text(value, Modifier.clipToBounds().fillMaxWidth(), Color(color), style = style.copy(fontSize = size))
        }
    }
}

/**
 * [content] laid out as it is, but asked its widths and heights before it is measured (as a dialog sizes itself to
 * its rows), it answers as a Text of [value] in [style] would: BoxWithConstraints cannot answer them at all.
 */
@Composable
private fun AsText(
    value: String,
    style: TextStyle,
    modifier: Modifier,
    oneLine: Boolean,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val direction = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer()
    val policy = remember(value, style, oneLine, density, fonts, direction, measurer) {
        val resolved = resolveDefaults(style, direction)
        val intrinsics = ParagraphIntrinsics(value, resolved, density = density, fontFamilyResolver = fonts)
        TextSizes(value, style, oneLine, intrinsics, measurer)
    }
    Layout(content, modifier, policy)
}

/** What a Text of [value] in [style] answers when asked its widths and heights; on one line when [oneLine]. */
private class TextSizes(
    private val value: String,
    private val style: TextStyle,
    private val oneLine: Boolean,
    private val intrinsics: ParagraphIntrinsics,
    private val measurer: TextMeasurer,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val placed = measurables.map { it.measure(constraints) }
        return layout(placed.maxOfOrNull { it.width } ?: 0, placed.maxOfOrNull { it.height } ?: 0) {
            placed.forEach { it.place(0, 0) }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        ceil(intrinsics.minIntrinsicWidth).toInt()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        ceil(intrinsics.maxIntrinsicWidth).toInt()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        heightAt(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        heightAt(width)

    private fun heightAt(width: Int) =
        measurer.measure(value, style, maxLines = if (oneLine) 1 else Int.MAX_VALUE, constraints = Constraints(
            maxWidth = width.coerceAtLeast(0))).size.height
}
