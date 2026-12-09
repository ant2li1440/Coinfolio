package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.DrawnRow
import kotlin.math.roundToInt

/**
 * [rows] drawn one under another in one Compose view, as wide as it: the page's column of coin rows. It is made anew
 * when the rows change, as the column's row Views were.
 */
internal class DrawnColumn(context: Context, private val rows: List<DrawnRow>) {
    /** Where each row was last placed in the view, by its key. */
    private val placed = HashMap<Any, LayoutCoordinates>()
    private val view = ComposeView(context).apply { setContent { Rows() } }

    fun view(): View = view

    @Composable
    private fun Rows() {
        Column(Modifier.fillMaxWidth()) {
            for (row in rows) {
                Box(Modifier.fillMaxWidth().onPlaced { placed[row.key] = it }) { row.Content() }
            }
        }
    }

    /**
     * Where the top of each row at least partly on screen is, on screen, by the row's key, as RowsList's
     * drawnRowsOnScreen tells of the rows of a list.
     */
    fun rowsOnScreen(): Map<Any, Int> {
        val visible = Rect()
        if (!view.isAttachedToWindow || !view.getGlobalVisibleRect(visible)) return emptyMap()
        val inWindow = IntArray(2).also { view.getLocationInWindow(it) }[1]
        val onScreen = IntArray(2).also { view.getLocationOnScreen(it) }[1]
        val result = HashMap<Any, Int>()
        for ((key, row) in placed) {
            if (!row.isAttached) continue
            val top = row.positionInRoot().y.roundToInt()
            if (inWindow + top < visible.bottom && inWindow + top + row.size.height > visible.top) {
                result[key] = onScreen + top
            }
        }
        return result
    }
}
