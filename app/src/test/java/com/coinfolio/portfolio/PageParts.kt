package com.coinfolio.portfolio

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.widget.LinearLayout
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
import com.coinfolio.portfolio.ui.kit.PAGE_TAG
import com.coinfolio.portfolio.ui.kit.PageColumn
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.PageView
import kotlin.math.roundToInt

/**
 * Adds [part] (when there is one) at the end of this column in a Compose view of its own, as the page under its
 * heading was added when the page was a column of Views: for the tests of that part alone.
 */
internal fun LinearLayout.addPart(part: PagePart?) {
    part ?: return
    addView(ComposeView(context).apply { setContent { part.Content() } })
}

/**
 * Scrolls a page drawn as one Compose view ([page], scrolled by [scroll]) as little as brings [rect] (on screen) into
 * view, as a ScrollView brings a View's rectangle on screen (ScrollView.requestChildRectangleOnScreen).
 */
internal fun showOnPage(page: View, scroll: ScrollState, rect: Rect) {
    // Where the page is on screen: all of its view but the tabs under it, if there are any.
    val place = UiNodes.tagged(page, PAGE_TAG).singleOrNull() ?: IntArray(2).also { page.getLocationOnScreen(it) }
        .let { Rect(it[0], it[1], it[0] + page.width, it[1] + page.height) }
    val top = place.top
    val bottom = place.bottom
    val delta = when {
        rect.bottom > bottom && rect.top > top ->
            if (rect.height() > place.height()) rect.top - top else rect.bottom - bottom
        rect.top < top && rect.bottom < bottom ->
            if (rect.height() > place.height()) rect.bottom - bottom else rect.top - top
        else -> 0
    }
    scroll.dispatchRawDelta(delta.toFloat())
}

/** The parts [add] puts on a page, in order. */
internal fun partsOf(add: (MutableList<PagePart>) -> Unit): List<PagePart> = ArrayList<PagePart>().also(add)

/**
 * [parts] drawn as the app draws a page: a page's Compose view ([PageView]) showing them one under another from its
 * top, with [padding] (in pixels) round them as the screen's column has, scrolled by [scroll].
 */
internal fun partsView(
    activity: Activity,
    parts: List<PagePart>,
    padding: Rect = Rect(),
    scroll: ScrollState = ScrollState(0),
): PageView = PageView(activity, null).apply { content = PageColumn(parts, padding, scroll) }

/**
 * A long page's list of rows ([LazyRows]) under no parts yet, drawn by a page's Compose view of its own: the list's
 * [RowsList.view].
 */
internal fun rowsOnPage(activity: Activity): LazyRows {
    val page = PageView(activity, null)
    return LazyRows(page, 0) { _, _ -> }.also { page.content = it }
}

/** The parts a page shows one under another ([partsView]). */
internal val PageView.parts: List<PagePart> get() = (content as PageColumn).parts

/** Where each part of [page], a page drawn as one Compose view, is on screen, all of it, in order. */
internal fun partBounds(page: View): List<Rect> = UiNodes.tagged(page, PAGE_PART_TAG, whole = true)

/**
 * Where a part of a page (this) has what it shows: under the [top] dp it keeps over it (KitPages.spaced), in whole
 * pixels as ViewKit.dp rounds them.
 */
internal fun Rect.under(top: Int, density: Float): Rect =
    Rect(left, this.top + (top * density).roundToInt(), right, bottom)
