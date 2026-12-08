package com.coinfolio.portfolio.ui.kit

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.coinfolio.portfolio.I18n
import kotlin.math.ceil

/**
 * The result for all time under a value: the [change] in percent with its arrow and the [absolute] amount, in their
 * colours as shown ([tone] and [muted]); the change on a pill of [surface], or on none when null.
 */
class KitResultLook(val change: String, val absolute: String, val tone: Int, val muted: Int, val surface: Int?)

private const val RESULT_SP = 13
private const val PILL_SIDES_DP = 10
private const val PILL_ENDS_DP = 4
private const val PILL_CORNER_DP = 14
private const val AMOUNT_START_DP = 10
private const val UNDER_PILL_DP = 4
private const val AMOUNT_SMALLEST_SP = 9

/** From 9sp up to the result's 13sp: the sizes an amount under the pill can shrink to. */
private val UNDER_PILL_SIZES = AMOUNT_SMALLEST_SP..RESULT_SP

/**
 * As the row of Views was: the change in semi-bold 13sp, 10dp aside and 4dp above and below, on its pill with
 * corners of 14dp; then, 10dp on, the amount in 13sp, as wide as itself or, too long, over as many lines as it
 * takes in the room left, broken between its words; the two centred on each other. When the room left would break
 * a word of the amount — a long amount with large type on a narrow page — the amount goes whole under the pill, 4dp
 * below it, in all the width; and when even that would break one, smaller, as far as 9sp (underPillSize). The 13sp
 * as TextView made them in pixels (kitViewSize): with the system's type made larger, Compose grows them a little
 * more on Androids before 14.
 */
@Composable
fun KitResult(look: KitResultLook) {
    val bold = kitType(kitViewSize(RESULT_SP), bold = true)
    val plain = kitType(kitViewSize(RESULT_SP))
    val changeWidth = textWidth(look.change, bold)
    val amountWidth = textWidth(look.absolute, plain)
    val corner = with(LocalDensity.current) { kitPixels(PILL_CORNER_DP).toPx() }
    val pill = look.surface?.let { Modifier.surface(it, corner) } ?: Modifier
    val change = pill
        .padding(horizontal = kitPixels(PILL_SIDES_DP), vertical = kitPixels(PILL_ENDS_DP))
        .widthIn(max = changeWidth)
    val measurer = rememberTextMeasurer()
    val shown = I18n.tr(look.absolute) ?: look.absolute
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        // What the Row leaves the amount: the width less the pill and the amount's own 10dp, in whole pixels. With
        // no bound to the width (measured for how wide it would be) the amount always has room beside the pill.
        val beside = with(LocalDensity.current) {
            constraints.maxWidth - changeWidth.roundToPx() - 2 * kitPixels(PILL_SIDES_DP).roundToPx() -
                kitPixels(AMOUNT_START_DP).roundToPx()
        }
        val wordsFit = !constraints.hasBoundedWidth ||
            remember(shown, plain, beside, measurer) { measurer.breaksBetweenWords(shown, plain, beside) }
        if (wordsFit) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
                KitLabel(look.change, bold, look.tone, change)
                val amount = Modifier
                    .weight(1f, fill = false)
                    .padding(start = kitPixels(AMOUNT_START_DP))
                    .widthIn(max = amountWidth)
                KitLabel(look.absolute, plain, look.muted, amount)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                KitLabel(look.change, bold, look.tone, change)
                val whole = remember(shown, plain, width, measurer) { measurer.breaksBetweenWords(shown, plain, width) }
                val sized = if (whole) plain else plain.copy(fontSize = underPillSize(shown, plain, width))
                val amount = Modifier
                    .padding(top = kitPixels(UNDER_PILL_DP))
                    .widthIn(max = textWidth(look.absolute, sized))
                KitLabel(look.absolute, sized, look.muted, amount)
            }
        }
    }
}

/**
 * The size of an amount under the pill whose words are too wide even for all the [width]: as TextView's auto-size
 * would make it, from 13sp down to 9sp, the largest at which its lines break only between its words.
 */
@Composable
private fun underPillSize(text: String, style: TextStyle, width: Int): TextUnit =
    kitAutoSize(text, style, UNDER_PILL_SIZES, Constraints(maxWidth = width)) { it.breaksBetweenWords() }

/** Whether [text] in [style], laid out [room] pixels wide, breaks only between its words. */
private fun TextMeasurer.breaksBetweenWords(text: String, style: TextStyle, room: Int): Boolean =
    room > 0 && measure(text, style, constraints = Constraints(maxWidth = room)).breaksBetweenWords()

/** Whether the text breaks only between its words: each line but the last ends in a space. */
private fun TextLayoutResult.breaksBetweenWords(): Boolean =
    (0 until lineCount - 1).all { layoutInput.text[getLineEnd(it) - 1] == ' ' }

/**
 * A fill of [color] with corners of [corner] pixels, drawn as ViewKit.lightSurface's GradientDrawable draws it: a
 * round rectangle painted by a gradient from the colour to itself. (Compose's own rounded fill smooths the corners a
 * shade differently.)
 */
private fun Modifier.surface(color: Int, corner: Float) = drawBehind {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val colors = intArrayOf(color, color)
    paint.shader = LinearGradient(0f, 0f, size.width, size.height, colors, null, Shader.TileMode.CLAMP)
    paint.color = android.graphics.Color.BLACK // the gradient gives the colour; black only makes it opaque
    drawContext.canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, corner, corner, paint)
}

/**
 * The width a wrap_content TextView gave [text] in [style] on one line: its line's width rounded up to a whole
 * pixel, after the translation KitLabel makes.
 */
@Composable
private fun textWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val shown = I18n.tr(text) ?: text
    val pixels = remember(shown, style, measurer) { ceil(measurer.measure(shown, style).getLineRight(0)).toInt() }
    return with(LocalDensity.current) { pixels.toDp() }
}
