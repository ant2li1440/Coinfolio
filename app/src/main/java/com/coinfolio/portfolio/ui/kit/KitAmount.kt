package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n

/* The amount of a value as the home page and a coin's page show it, as large as fits, as its TextView was. */

private const val SMALLEST_SP = 10
private const val TEXT_VIEW_SMALLEST_SP = 20
private const val LARGEST_SP = 46

/** The sizes its TextView's auto-size had, from 20sp to 46sp; and below them, for an amount too long for those. */
private val TEXT_VIEW_SIZES = TEXT_VIEW_SMALLEST_SP..LARGEST_SP
private val SMALLER_SIZES = SMALLEST_SP..TEXT_VIEW_SMALLEST_SP

/**
 * The [amount] in [ink], as a one-line TextView with auto-size showed it: the type ViewKit.text gave [sp] (a figure
 * from 20sp up, a text below), then sized from 46sp down to 20sp to the largest at which it is whole on one line in
 * the room [modifier] gives it; placed in the room by [alignment]. One line, not more: allowed two, a very long
 * amount would rather break mid-number at a larger size.
 *
 * Too long even at 20sp, its TextView showed only its first line: another number than the amount. Instead it goes
 * on from 20sp down to 10sp (steps of their own: TextView's steps begin at the smallest size, and with the
 * system's type made larger on Android 14 steps begun lower fall on other pixels); and too long even at 10sp, it
 * ends in an ellipsis.
 */
@Composable
fun KitAmount(amount: String, sp: Int, ink: Int, modifier: Modifier, alignment: Alignment) {
    BoxWithConstraints(modifier, contentAlignment = alignment) {
        val style = kitType(sp.sp)
        val shown = I18n.tr(amount) ?: amount
        val room = constraints
        val whole = { laid: TextLayoutResult -> laid.lineCount == 1 && laid.size.height <= room.maxHeight }
        val usual = kitAutoSize(shown, style, TEXT_VIEW_SIZES, room, whole)
        val measurer = rememberTextMeasurer()
        val fits = remember(shown, style, usual, room, measurer) {
            val width = Constraints(maxWidth = room.maxWidth)
            whole(measurer.measure(shown, style.copy(fontSize = usual), constraints = width))
        }
        val size = if (fits) usual else kitAutoSize(shown, style, SMALLER_SIZES, room, whole)
        Text(
            shown,
            color = Color(ink),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = style.copy(fontSize = size),
        )
    }
}
