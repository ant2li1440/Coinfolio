package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/**
 * A text of a dialog or form as the TextView it replaces drew it (ViewKit.text): [value] at [size] (from 20 up, a
 * heading in Cormorant a quarter larger) sized as a TextView sizes its text, in [color], semi-bold when [bold],
 * and, where it is only given room (a dialog finding how wide to be), only as wide as its text needs, as
 * the TextView was, not all the room. [modifier] goes round the text.
 */
@Composable
fun KitFormText(value: String, size: Int, color: Int, bold: Boolean, modifier: Modifier = Modifier) =
    Box(Modifier.width(IntrinsicSize.Max)) { KitLabel(value, kitFormType(size, bold), color, modifier) }

/**
 * [value] as KitFormText draws it, but broken only between its words (KitWholeWords): a form's label in a narrow
 * column, which with the system's type made much larger would otherwise break mid-word («Колич / ество»).
 */
@Composable
fun KitFormWords(value: String, size: Int, color: Int, bold: Boolean) =
    Box(Modifier.width(IntrinsicSize.Max)) { KitWholeWords(value, kitFormType(size, bold), color) }

/** The type of a dialog's or form's text at [size] (KitFormText), semi-bold when [bold]. */
@Composable
fun kitFormType(size: Int, bold: Boolean): TextStyle =
    kitType(size.sp, bold).copy(fontSize = kitViewSize(kitShownSp(size)))

/**
 * What a line of a form drawn by Compose says, changing as the form is used (what a search is doing, what is wrong
 * with what was typed, what a form works out from it): set from outside Compose, so written in a snapshot of its own
 * and applied at once; drawn in the next frame.
 */
class KitLineText {
    private var said by mutableStateOf("")

    /** What the line says, as it was given. */
    val text: String get() = said

    /** Says [text] from now on; nothing, for null. */
    fun setText(text: String?) {
        Snapshot.withMutableSnapshot { said = text.orEmpty() }
    }
}
