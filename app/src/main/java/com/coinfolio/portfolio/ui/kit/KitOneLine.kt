package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/** The least a one-line text shrinks to. */
private const val ONE_LINE_SMALLEST_SP = 6

/**
 * [value] in [style] and [color] on one line, never broken: as it is when it fits the room [modifier] gives it; when
 * it does not (with the system's type made much larger), shrunk step by step until it does, down to 6sp, and only
 * then shortened with «…». For an amount, a percent or a ticker: broken in two it reads as two numbers.
 */
@Composable
fun KitOneLine(value: String, style: TextStyle, color: Int, modifier: Modifier = Modifier, align: TextAlign? = null) {
    BoxWithConstraints(modifier) {
        val room = Constraints(maxWidth = constraints.maxWidth)
        val measurer = rememberTextMeasurer()
        val fits = remember(value, style, room, measurer) {
            measurer.measure(value, style, constraints = room).lineCount == 1
        }
        val largest = style.fontSize.value.toInt()
        val size = if (fits) style.fontSize else kitFittedSize(value, style, ONE_LINE_SMALLEST_SP, largest, room)
        Text(
            value,
            color = Color(color),
            textAlign = align,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = style.copy(fontSize = size),
        )
    }
}
