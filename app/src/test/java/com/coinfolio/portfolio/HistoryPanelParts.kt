package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
import com.coinfolio.portfolio.ui.kit.PageColumn

/** [block] drawn alone in a view, as the history panel (HistoryPanel) draws it under its controls. */
internal fun blockView(context: Context, block: ChartBlock): View =
    ComposeView(context).apply { setContent { block.Content() } }

/** [lines] drawn alone in a view, as the history panel (HistoryPanel) draws them after its chart. */
internal fun linesView(context: Context, lines: HistoryStatus): View =
    ComposeView(context).apply { setContent { lines.Content() } }

/**
 * The history panel of the page on screen: a part of the page drawn as one Compose view ([drawer]), which [scroll]
 * scrolls. Where its parts are is said on screen, all of each, also what the page has scrolled out of sight.
 */
internal class ShownPanel(val panel: HistoryPanel, private val drawer: View, private val scroll: ScrollState) {
    private fun origin() = IntArray(2).also { drawer.getLocationOnScreen(it) }

    private fun onScreen(rect: Rect) = Rect(rect).apply { origin().let { offset(it[0], it[1]) } }

    /** Where the panel is on screen. */
    val bounds: Rect get() = onScreen(panel.bounds!!)

    /** Where the inside of the panel is on screen: within its card, or all of it. */
    val inside: Rect get() = Rect(panel.inside!!).apply { bounds.let { offset(it.left, it.top) } }

    /** Where the rows from [top] to [top] + [height] of the panel (from its top) are on screen, as wide as it. */
    fun rows(top: Int, height: Int): Rect = bounds.let { Rect(it.left, it.top + top, it.right, it.top + top + height) }

    /** Where [lines] of the panel are on screen. */
    fun placeOf(lines: HistoryStatus): Rect = onScreen(lines.place!!)

    /** The texts of the panel. */
    fun texts(): List<UiNodes.Text> = UiNodes.texts(drawer, whole = true).filter { bounds.contains(it.bounds) }

    /** Where the controls among [lines] of the panel are (their button, if they have one). */
    fun controlsOf(lines: HistoryStatus): List<Rect> {
        val region = placeOf(lines)
        return UiNodes.all(drawer, whole = true).map { it.bounds }
            .filter { it.top >= region.top && it.bottom <= region.bottom }
    }

    /** How far the panel stands under what is over it on its page. */
    fun gapOver(): Int {
        // The panel's part of the page starts where the part over it ends.
        val panel = bounds
        val part = UiNodes.tagged(drawer, PAGE_PART_TAG, whole = true).first { it.contains(panel) }
        return panel.top - part.top
    }

    /**
     * Scrolls the page as little as brings [rect] (on screen) into view, as a ScrollView brings a View's rectangle
     * on screen (ScrollView.requestChildRectangleOnScreen).
     */
    fun show(rect: Rect) = showOnPage(drawer, scroll, rect)
}

/**
 * The history panel on the page of [fixture] that shows [text], a part of the page drawn as one Compose view; null
 * when there is none.
 */
internal fun shownPanel(fixture: ScreensVisualTest, text: String?): ShownPanel? {
    val column = fixture.get("column") as PageColumn? ?: return null
    val shown = column.parts.firstNotNullOfOrNull { it as? HistoryPanel }
        ?.let { ShownPanel(it, fixture.get("pageView") as View, fixture.get("columnScroll") as ScrollState) }
    return shown?.takeIf { panel -> panel.texts().any { it.value == text } }
}
