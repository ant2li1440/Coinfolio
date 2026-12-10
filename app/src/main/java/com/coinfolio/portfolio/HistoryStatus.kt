package com.coinfolio.portfolio

import android.graphics.Rect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier
import kotlin.math.roundToInt

/**
 * Lines of the history panel (HistoryPanel), drawn by Compose in it as they were laid out with a view for each: the
 * lines under its chart (HistoryDownloads), the warning that the history on the device is damaged (HistoryPage), the
 * quotes' status (QuoteControls). First its notes ([note]: what the quotes lack, the sources, how the download went,
 * the warning), each drawn as ViewKit.addNote drew one. Then a line whose text changes ([progress]: the download's, the
 * quotes' status), drawn as a TextView from ViewKit.text was, with nothing around it, and changed on screen by
 * [showProgress]. Then a [button] («Повторить загрузку», «Начать историю заново», «↻ Обновить цены и историю»), 4dp
 * above and below it, as ViewKit.pageButton placed one; [usable] makes it usable or not while it is on screen, as
 * setEnabled did the button's View. All of it but those changes is given before the panel is placed on the page.
 */
internal class HistoryStatus(private val motion: BooleanSupplier) {
    /** A line of [size] sp in [color]. */
    private class Line(val text: String, val size: Int, val color: Int)

    private val notes = mutableListOf<Line>()
    private var progressLine: Line? = null
    private val progressText = mutableStateOf("")
    private var action: PageAction? = null
    private val actionUsable = mutableStateOf(true)

    /**
     * Where the lines are in the view that draws them (the panel, or the page it is a part of), in its pixels, once
     * they are laid out; all of them, also where the page has scrolled them out of sight.
     */
    var place: Rect? = null
        private set

    /** A note under the ones before it. */
    fun note(text: String, size: Int, color: Int) {
        notes += Line(text, size, color)
    }

    /** The download's progress under the notes, saying [text] until [showProgress] says otherwise. */
    fun progress(text: String, size: Int, color: Int) {
        progressLine = Line("", size, color)
        showProgress(text)
    }

    /**
     * The progress says [text] now. The download tells it from outside Compose, also once the page is gone, so the
     * text is written in a snapshot of its own and applied at once: a plain write would stay pending in the global
     * snapshot until something applied it (see SyncLine).
     */
    fun showProgress(text: String) {
        Snapshot.withMutableSnapshot { progressText.value = text }
    }

    /** The button under the notes. */
    fun button(action: PageAction) {
        this.action = action
    }

    /**
     * The button can be used, or not, as [usable] says (and as its action allows). Told from outside Compose, so it
     * is written in a snapshot of its own and applied at once, as [showProgress] is.
     */
    fun usable(usable: Boolean) {
        Snapshot.withMutableSnapshot { actionUsable.value = usable }
    }

    @Composable fun Content() {
        Column(
            Modifier.fillMaxWidth().onGloballyPositioned { placed ->
                val at = placed.positionInRoot()
                val left = at.x.roundToInt()
                val top = at.y.roundToInt()
                place = Rect(left, top, left + placed.size.width, top + placed.size.height)
            },
        ) {
            for (note in notes) KitSpaced(note.text, note.size.sp, note.color)
            progressLine?.let { KitLabel(progressText.value, kitType(it.size.sp), it.color) }
            action?.let {
                val shown = if (actionUsable.value) it else PageAction(it.label, it.look, false, it.tap)
                KitPageAction(shown, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
            }
        }
    }

    private companion object {
        const val BUTTON_MARGIN_DP = 4
    }
}
