package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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

    /**
     * A note of a dialog or form (ViewKit.addFormNote), below 20sp: as [view] draws one, but at [size] sized as a
     * TextView sizes its text, and, where it is only given room (a dialog finding how wide to be), only as wide as
     * its text needs, as the TextView was, not all the room.
     */
    @JvmStatic
    fun formView(context: Context, value: String?, size: Int, color: Int): View =
        note(context, color) { shown -> FormNote(value.orEmpty(), size, shown) }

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

@Composable
private fun FormNote(value: String, size: Int, color: Int) =
    Box(Modifier.width(IntrinsicSize.Max)) {
        val type = kitType(size.sp).copy(fontSize = kitViewSize(size))
        KitLabel(value, type, color, Modifier.padding(vertical = ENDS_DP.dp))
    }
