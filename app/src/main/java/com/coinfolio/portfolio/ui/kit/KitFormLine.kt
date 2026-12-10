package com.coinfolio.portfolio.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R

/**
 * A text of a dialog or form as the TextView it replaces drew it (ViewKit.text): [value] at [size] (from 20 up, a
 * heading in Cormorant a quarter larger) sized as a TextView sizes its text, in [color], semi-bold when [bold],
 * translated; and, where it is only given room (a dialog finding how wide to be), only as wide as its text needs, as
 * the TextView was, not all the room. [modifier] goes round the text.
 */
@Composable
fun KitFormText(value: String, size: Int, color: Int, bold: Boolean, modifier: Modifier = Modifier) =
    Box(Modifier.width(IntrinsicSize.Max)) { KitLabel(value, kitFormType(size, bold), color, modifier) }

/** The type of a dialog's or form's text at [size] (KitFormText), semi-bold when [bold]. */
@Composable
fun kitFormType(size: Int, bold: Boolean): TextStyle =
    kitType(size.sp, bold).copy(fontSize = kitViewSize(kitShownSp(size)))

/**
 * A line of a dialog or form that changes as the form is used (ViewKit.formLine): what a search is doing, what is
 * wrong with what was typed, what a form works out from it. Drawn by Compose ([KitFormText]) at [size] sp, semi-bold
 * when [bold]; a line high while it says nothing, as the TextView was. Its colour is held as a note's is, so a dialog
 * restyled when the theme changes gives it the new one ([KitNote.recolor]). Only made from code, so it needs no
 * layout constructors.
 */
@SuppressLint("ViewConstructor")
class KitFormLineView(context: Context, private val size: Int, color: Int, private val bold: Boolean) :
    AbstractComposeView(context) {
    private var said by mutableStateOf("")
    private var live by mutableStateOf(false)
    private val tone = mutableIntStateOf(color)

    init {
        setTag(R.id.kit_note_color, tone)
    }

    /**
     * Says [text] from now on; nothing, for null. The change comes from outside Compose, so it is written in a snapshot
     * of its own and applied at once (as KitNote.recolor writes a colour); it is drawn in the next frame.
     */
    fun setText(text: String?) {
        Snapshot.withMutableSnapshot { said = text.orEmpty() }
    }

    /** What the line says, as it was given (before it is translated). */
    fun getText(): String = said

    /** A screen reader says each new text of a polite line as it comes (a live region), as a TextView's was said. */
    fun setPolite(polite: Boolean) {
        live = polite
    }

    @Composable
    override fun Content() {
        val spoken = if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
        KitFormText(said, size, tone.intValue, bold, spoken)
    }
}

/**
 * What a line of a form drawn as one Compose view says, changing as the form is used (as [KitFormLineView] says it):
 * set from outside Compose, so written in a snapshot of its own and applied at once; drawn in the next frame.
 */
class KitLineText {
    private var said by mutableStateOf("")

    /** What the line says, as it was given (before it is translated). */
    val text: String get() = said

    /** Says [text] from now on; nothing, for null. */
    fun setText(text: String?) {
        Snapshot.withMutableSnapshot { said = text.orEmpty() }
    }
}
