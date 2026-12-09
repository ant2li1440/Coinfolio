package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.coinfolio.portfolio.ui.kit.DrawnRow
import java.util.function.IntFunction
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * [RowsList] as a LazyColumn: the column and the footer are Views it holds, each in a frame of its own; each row is a
 * View held so, or a row it draws itself ([DrawnRow]). Rows are made when they come on screen and let go when they
 * leave it.
 */
@Suppress("TooManyFunctions") // each function but the Compose ones is one of RowsList's
internal class LazyRows(
    private val context: Context,
    private val column: LinearLayout,
    private val side: Int,
    private val motion: RowsList.Motion,
) : RowsList {
    /**
     * Rows shown together, made by [make] as Views or by [draw] as rows the list draws: a new batch is made anew, also
     * at the places of the last one.
     */
    private class Batch(val count: Int, val make: IntFunction<View>?, val draw: IntFunction<DrawnRow>?, val gap: Int)

    private val state = LazyListState()
    private var batch by mutableStateOf(Batch(0, null, null, 0))
    private var footer by mutableStateOf<View?>(null)

    /** The rows composed now, by item: Views, and rows the list draws. */
    private val made = HashMap<Int, View>()
    private val drawn = HashMap<Int, DrawnRow>()
    private var scope: CoroutineScope? = null
    private val list = Items()

    init {
        column.layoutParams =
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /**
     * The list on screen. It is composed when first measured, not when put on the page: by then the page has given it
     * its rows, its footer and the place to show, and its first frame has them.
     */
    private inner class Items : AbstractComposeView(context) {
        override val shouldCreateCompositionOnAttachedToWindow: Boolean get() = false

        @Composable
        override fun Content() = Rows()
    }

    @Composable
    private fun Rows() {
        scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            snapshotFlow { state.isScrollInProgress }.drop(1).collect { motion.changed(this@LazyRows, it) }
        }
        val batch = batch
        val footer = footer
        LazyColumn(Modifier.fillMaxSize(), state) {
            item(COLUMN) { Held(column) }
            items(batch.count) { index ->
                key(batch) {
                    val draw = batch.draw
                    if (draw != null) {
                        Drawn(batch, index, draw)
                    } else {
                        AndroidView(
                            factory = { row(batch, index) },
                            modifier = Modifier.fillMaxWidth(),
                            onRelease = { frame -> if (made[index + 1]?.parent === frame) made.remove(index + 1) },
                        )
                    }
                }
            }
            if (footer != null) item(FOOTER) { Held(footer) }
        }
    }

    /**
     * [view] as an item, taken from the frame it had: the list lets an item's frame go when it leaves the screen, and
     * makes a new one when it comes back.
     */
    @Composable
    private fun Held(view: View) {
        AndroidView(
            factory = {
                (view.parent as? ViewGroup)?.removeView(view)
                Frame().apply { addView(view) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    /** The drawn row at [index] of [batch], [side] px from each edge, with the batch's gap under it. */
    @Composable
    private fun Drawn(batch: Batch, index: Int, draw: IntFunction<DrawnRow>) {
        val row = remember(batch, index) { draw.apply(index) }
        DisposableEffect(row) {
            drawn[index + 1] = row
            onDispose { if (drawn[index + 1] === row) drawn.remove(index + 1) }
        }
        val edge = with(LocalDensity.current) { side.toDp() }
        val gap = with(LocalDensity.current) { batch.gap.toDp() }
        Box(Modifier.fillMaxWidth().padding(start = edge, end = edge, bottom = gap)) { row.Content() }
    }

    /** The row at [index] of [batch] in a frame [side] px from each edge, with the batch's gap under it. */
    private fun row(batch: Batch, index: Int): View {
        val row = batch.make!!.apply(index)
        made[index + 1] = row
        return Frame().apply {
            setPadding(side, 0, side, batch.gap)
            addView(row)
            I18n.translateTree(this)
        }
    }

    /**
     * An item's frame. A view inside it asking to be seen (a field taking focus) has the list scrolled to it, as a
     * ScrollView or a ListView scrolls to it.
     */
    private inner class Frame : FrameLayout(context) {
        override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean {
            val childAt = IntArray(2).also { child.getLocationInWindow(it) }
            val listAt = IntArray(2).also { list.getLocationInWindow(it) }
            val top = childAt[1] - child.scrollY + rectangle.top - listAt[1]
            val bottom = top + rectangle.height()
            val delta = when {
                bottom > list.height && top > 0 -> min(bottom - list.height, top)
                top < 0 -> top
                else -> 0
            }
            if (delta == 0) return false
            if (immediate) {
                state.dispatchRawDelta(delta.toFloat())
            } else {
                scope?.launch { state.animateScrollBy(delta.toFloat()) }
            }
            return true
        }
    }

    override fun view(): View = list

    override fun setRows(count: Int, makeRow: IntFunction<View>, rowGap: Int) {
        batch = Batch(count, makeRow, null, rowGap)
    }

    override fun setDrawnRows(count: Int, makeRow: IntFunction<DrawnRow>, rowGap: Int) {
        batch = Batch(count, null, makeRow, rowGap)
    }

    override fun addFooter(footer: View) {
        this.footer = footer
    }

    override fun count(): Int = 1 + batch.count + if (footer != null) 1 else 0

    override fun laidOut(): Boolean = state.layoutInfo.visibleItemsInfo.isNotEmpty()

    override fun firstShown(): Int = state.firstVisibleItemIndex

    override fun lastShown(): Int = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0

    override fun firstTop(): Int = -state.firstVisibleItemScrollOffset

    override fun showAt(item: Int, top: Int) {
        state.requestScrollToItem(item, -top)
    }

    override fun scrollBy(px: Int) {
        state.dispatchRawDelta(px.toFloat())
    }

    override fun glideTo(item: Int) {
        scope?.launch { state.animateScrollToItem(item) }
    }

    override fun canScroll(direction: Int): Boolean =
        if (direction > 0) state.canScrollForward else state.canScrollBackward

    override fun rowsShown(): List<View> = state.layoutInfo.visibleItemsInfo.mapNotNull { made[it.index] }

    override fun drawnRowsOnScreen(): Map<Any, Int> {
        val top = IntArray(2).also { list.getLocationOnScreen(it) }[1]
        return state.layoutInfo.visibleItemsInfo
            .mapNotNull { item -> drawn[item.index]?.let { it.key to top + item.offset } }
            .toMap()
    }

    private companion object {
        const val COLUMN = "column"
        const val FOOTER = "footer"
    }
}
