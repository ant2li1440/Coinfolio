package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
import com.coinfolio.portfolio.ui.kit.PageColumnView

/** [block] drawn alone in a view, as the history panel (HistoryPanel) draws it under its controls. */
internal fun blockView(context: Context, block: ChartBlock): View =
    ComposeView(context).apply { setContent { block.Content() } }

/** [lines] drawn alone in a view, as the history panel (HistoryPanel) draws them after its chart. */
internal fun linesView(context: Context, lines: HistoryStatus): View =
    ComposeView(context).apply { setContent { lines.Content() } }

/**
 * The history panel of the page on screen, whatever draws it ([drawer]): the panel itself, a View in a page of Views,
 * or the page drawn as one Compose view it is a part of, which [scroll] scrolls. Where its parts are is said on
 * screen, all of each, also what the page has scrolled out of sight.
 */
internal class ShownPanel(val panel: HistoryPanel, private val drawer: View, private val scroll: ScrollState?) {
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
        if (scroll == null) {
            val page = panel.parent as ViewGroup
            return panel.top - page.getChildAt(page.indexOfChild(panel) - 1).bottom
        }
        // The panel's part of the page starts where the part over it ends.
        val panel = bounds
        val part = UiNodes.tagged(drawer, PAGE_PART_TAG, whole = true).first { it.contains(panel) }
        return panel.top - part.top
    }

    /**
     * Scrolls the page as little as brings [rect] (on screen) into view, as a ScrollView brings a View's rectangle
     * on screen (ScrollView.requestChildRectangleOnScreen).
     */
    fun show(rect: Rect) {
        if (scroll != null) {
            showOnPage(drawer, scroll, rect)
        } else {
            val at = bounds
            panel.requestRectangleOnScreen(Rect(rect).apply { offset(-at.left, -at.top) }, true)
        }
    }
}

/**
 * The history panel on the page of [fixture] that shows [text]: a part of a page drawn as one Compose view, or a View
 * in the page's column; null when there is none.
 */
internal fun shownPanel(fixture: ScreensVisualTest, text: String?): ShownPanel? {
    val page = fixture.get("column") as PageColumnView?
    val shown = if (page != null) {
        page.parts.firstNotNullOfOrNull { it as? HistoryPanel }
            ?.let { ShownPanel(it, page, fixture.get("columnScroll") as ScrollState) }
    } else {
        (holdingView(fixture.get("content") as View, text) as? HistoryPanel)?.let { ShownPanel(it, it, null) }
    }
    return shown?.takeIf { panel -> panel.texts().any { it.value == text } }
}

/** The view that shows [text] under [view]: a text view, or the Compose view that draws it (alone, or with more). */
internal fun holdingView(view: View, text: String?): View? = when (view) {
    is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
    is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holdingView(view.getChildAt(it), text) }
    else -> null
}
