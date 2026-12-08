package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n

/* The amount of a value as the home page and a coin's page show it, as large as fits, as its TextView was. */

private const val SMALLEST_SP = 20
private const val LARGEST_SP = 46

/**
 * The [amount] in [ink], as a one-line TextView with auto-size showed it: the type ViewKit.text gave [sp] (a figure
 * from 20sp up, a text below), then sized from 46sp down to 20sp to the largest at which it is whole on one line in
 * the room [modifier] gives it; placed in the room by [alignment]. One line, not more: allowed two, a very long
 * amount would rather break mid-number at a larger size. Too long even at 20sp, only its first line shows, as the
 * TextView's did.
 */
@Composable
fun KitAmount(amount: String, sp: Int, ink: Int, modifier: Modifier, alignment: Alignment) {
    BoxWithConstraints(modifier, contentAlignment = alignment) {
        val style = kitType(sp.sp)
        val shown = I18n.tr(amount) ?: amount
        val size = kitFittedSize(shown, style, SMALLEST_SP, LARGEST_SP, constraints)
        Text(shown, color = Color(ink), maxLines = 1, style = style.copy(fontSize = size))
    }
}
