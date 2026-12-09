package com.coinfolio.portfolio

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/**
 * The lines under a history chart, as one view drawn by Compose, laid out as HistoryDownloads laid them out with a
 * view for each. First its notes ([note]: what the quotes lack, the sources, how the download went), each drawn as
 * ViewKit.addNote drew one. Then, while the download runs, its [progress], a line drawn as ViewKit.liveNote drew one
 * and changed on screen by [showProgress]; or a [button] («Повторить загрузку»), 4dp above and below it, as
 * ViewKit.pageButton placed one. All of it is given before the view is placed on the page. Only made from code
 * (HistoryDownloads), never from a layout file, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
internal class HistoryStatus(context: Context, private val motion: BooleanSupplier) : AbstractComposeView(context) {
    /** A line of [size] sp in [color]. */
    private class Line(val text: String, val size: Int, val color: Int)

    private val notes = mutableListOf<Line>()
    private var progressLine: Line? = null
    private val progressText = mutableStateOf("")
    private var action: PageAction? = null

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
     * text is written in a snapshot of its own and applied at once (as KitLiveNote's).
     */
    fun showProgress(text: String) {
        Snapshot.withMutableSnapshot { progressText.value = text }
    }

    /** The button under the notes. */
    fun button(action: PageAction) {
        this.action = action
    }

    @Composable override fun Content() {
        Column(Modifier.fillMaxWidth()) {
            for (note in notes) KitSpaced(note.text, note.size.sp, note.color)
            progressLine?.let { KitLabel(progressText.value, kitType(it.size.sp), it.color) }
            action?.let { KitPageAction(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
        }
    }

    private companion object {
        const val BUTTON_MARGIN_DP = 4
    }
}
