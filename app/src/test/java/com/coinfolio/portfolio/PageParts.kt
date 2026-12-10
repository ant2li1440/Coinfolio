package com.coinfolio.portfolio

import android.graphics.Rect
import android.view.View
import android.widget.LinearLayout
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.PagePart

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
    val at = IntArray(2).also { page.getLocationOnScreen(it) }
    val top = at[1]
    val bottom = at[1] + page.height
    val delta = when {
        rect.bottom > bottom && rect.top > top ->
            if (rect.height() > page.height) rect.top - top else rect.bottom - bottom
        rect.top < top && rect.bottom < bottom ->
            if (rect.height() > page.height) rect.bottom - bottom else rect.top - top
        else -> 0
    }
    scroll.dispatchRawDelta(delta.toFloat())
}
