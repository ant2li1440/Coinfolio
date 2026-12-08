package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints

/** Whether [text] in [style], laid out [room] pixels wide, breaks only between its words. */
internal fun TextMeasurer.breaksBetweenWords(text: String, style: TextStyle, room: Int): Boolean =
    room > 0 && measure(text, style, constraints = Constraints(maxWidth = room)).breaksBetweenWords()

/** Whether the text breaks only between its words: each line but the last ends in a space. */
internal fun TextLayoutResult.breaksBetweenWords(): Boolean =
    (0 until lineCount - 1).all { layoutInput.text[getLineEnd(it) - 1] == ' ' }
