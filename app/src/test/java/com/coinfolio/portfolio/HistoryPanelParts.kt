package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.compose.ui.platform.ComposeView

/** [block] drawn alone in a view, as the history panel (HistoryPanel) draws it under its controls. */
internal fun blockView(context: Context, block: ChartBlock): View =
    ComposeView(context).apply { setContent { block.Content() } }

/** [lines] drawn alone in a view, as the history panel (HistoryPanel) draws them after its chart. */
internal fun linesView(context: Context, lines: HistoryStatus): View =
    ComposeView(context).apply { setContent { lines.Content() } }

/**
 * Where the controls among [lines] of the panel are (their button, if they have one), from the panel's top: the
 * panel draws all its lines in one view, so a picture of some of them is cut out of it.
 */
internal fun HistoryPanel.controlsOf(lines: HistoryStatus): List<Rect> {
    val y = IntArray(2).also { getLocationOnScreen(it) }[1]
    val region = lines.place!!
    return UiNodes.all(this).map { Rect(it.bounds).apply { offset(0, -y) } }
        .filter { it.top >= region.top && it.bottom <= region.bottom }
}
