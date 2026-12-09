package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.view.View
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R

/**
 * A note in a column or panel that is still made of Views, drawn by Compose as ViewKit.addText drew it with a
 * TextView: [value] at [size] sp in [color], semi-bold when [bold] (a title), 5dp above and below ([KitSpaced]).
 * The colour comes as the note shows it: ViewKit mutes a gain or loss colour while the amounts are hidden.
 */
object KitNote {
    @JvmStatic
    @JvmOverloads
    fun view(context: Context, value: String?, size: Int, color: Int, bold: Boolean = false): View {
        val shown = mutableStateOf(color)
        return ComposeView(context).apply {
            setTag(R.id.kit_note_color, shown)
            setContent { KitSpaced(value.orEmpty(), size.sp, shown.value, bold) }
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
