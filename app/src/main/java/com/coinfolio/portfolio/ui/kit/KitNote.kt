package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R

/**
 * A note in a column or panel that is still made of Views (ViewKit.addNote), drawn by Compose as a TextView drew
 * it: [value] at [size] sp in [color], semi-bold when [bold] (a title), 5dp above and below ([KitSpaced]).
 * The colour comes as the note shows it: ViewKit mutes a gain or loss colour while the amounts are hidden.
 */
object KitNote {
    @JvmStatic
    @JvmOverloads
    fun view(context: Context, value: String?, size: Int, color: Int, bold: Boolean = false): View =
        note(context, color) { shown -> KitSpaced(value.orEmpty(), size.sp, shown, bold) }

    /** A note as a part of a page drawn as one Compose view (ViewKit.notePart), drawn as [view] draws one. */
    @JvmStatic
    fun part(value: String?, size: Int, color: Int): PagePart = object : PagePart {
        @Composable
        override fun Content() = KitSpaced(value.orEmpty(), size.sp, color)
    }

    /**
     * A note of a dialog or form (ViewKit.addFormNote), below 20sp: as [view] draws one, but as a TextView of a dialog
     * was ([KitFormText]): at [size] sized as the TextView sized it, and only as wide as its text needs while the
     * dialog finds how wide to be.
     */
    @JvmStatic
    fun formView(context: Context, value: String?, size: Int, color: Int): View =
        note(context, color) { shown -> KitFormNote(value.orEmpty(), size, shown) }

    /** A note drawn by [content] in the colour it is given, which [recolor] changes. */
    private fun note(context: Context, color: Int, content: @Composable (Int) -> Unit): View {
        val shown = mutableStateOf(color)
        return ComposeView(context).apply {
            setTag(R.id.kit_note_color, shown)
            setContent { content(shown.value) }
        }
    }

    /**
     * Gives the note drawn by [view] a new [color]: a dialog restyled when the theme changed while it was on screen
     * (AccountDialogs). Any other view stays as it is. The restyle comes from outside Compose, so the colour is
     * written in a snapshot of its own and applied at once (as HistoryStatus writes its changing line).
     */
    @JvmStatic
    fun recolor(view: View, color: Int) {
        @Suppress("UNCHECKED_CAST")
        val shown = view.getTag(R.id.kit_note_color) as? MutableState<Int> ?: return
        Snapshot.withMutableSnapshot { shown.value = color }
    }
}

private const val ENDS_DP = 5

/** A note of a dialog or form: [value] at [size] in [color] (KitFormText), 5dp above and below. */
@Composable
internal fun KitFormNote(value: String, size: Int, color: Int) =
    KitFormText(value, size, color, bold = false, Modifier.padding(vertical = ENDS_DP.dp))
