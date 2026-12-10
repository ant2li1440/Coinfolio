package com.coinfolio.portfolio

import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.Rect
import android.view.View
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
import androidx.compose.ui.platform.testTag
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.PageParts
import com.coinfolio.portfolio.ui.kit.PageTop
import com.coinfolio.portfolio.ui.kit.RevealsTop
import com.coinfolio.portfolio.ui.kit.paddingOf
import java.util.function.IntFunction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * [RowsList] as a LazyColumn: the page's parts first, with the column's padding round them, then the rows, each a row
 * it draws itself ([DrawnRow]), then the footer, a part of the page too ([PAGE_PART_TAG]). Rows are made when they come
 * on screen and let go when they leave it. As the page comes on screen its first part (the page's top row) can be
 * revealed apart ([reveal]).
 */
@Suppress("TooManyFunctions") // each function but the Compose ones is one of RowsList's or RevealsTop's
internal class LazyRows(
    private val context: Context,
    private val side: Int,
    private val motion: RowsList.Motion,
) : RowsList, RevealsTop {
    /** Rows shown together, made by [draw]: a new batch is made anew, also at the places of the last one. */
    private class Batch(val count: Int, val draw: IntFunction<DrawnRow>?, val gap: Int)

    /** The page's parts over the rows and the column's padding round them, in pixels. */
    private class Top(val parts: List<PagePart>, val padding: Rect)

    private val state = LazyListState()
    private var batch by mutableStateOf(Batch(0, null, 0))
    private var top by mutableStateOf(Top(emptyList(), Rect()))
    private var footer by mutableStateOf<PagePart?>(null)
    private val pageTop = PageTop()

    /** The rows composed now, by item. */
    private val drawn = HashMap<Int, DrawnRow>()
    private var scope: CoroutineScope? = null
    private val list = Items()

    /**
     * The list on screen. It is composed when first measured, not when put on the page: by then the page has given it
     * its parts, its rows, its footer and the place to show, and its first frame has them.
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
        pageTop.Motion()
        val batch = batch
        val top = top
        val footer = footer
        LazyColumn(Modifier.fillMaxSize(), state) {
            item(COLUMN) { PageParts(top.parts, pageTop, paddingOf(top.padding), Modifier.fillMaxWidth()) }
            val draw = batch.draw
            if (draw != null) items(batch.count) { index -> key(batch) { Drawn(batch, index, draw) } }
            if (footer != null) {
                item(FOOTER) {
                    Box(Modifier.fillMaxWidth().testTag(PAGE_PART_TAG), propagateMinConstraints = true) {
                        footer.Content()
                    }
                }
            }
        }
    }

    /** The row at [index] of [batch], [side] px from each edge, with the batch's gap under it. */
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

    override fun view(): View = list

    override fun setTop(parts: List<PagePart>, padding: Rect) {
        top = Top(parts, Rect(padding))
    }

    override fun setRows(count: Int, makeRow: IntFunction<DrawnRow>, rowGap: Int) {
        batch = Batch(count, makeRow, rowGap)
    }

    override fun addFooter(footer: PagePart) {
        this.footer = footer
    }

    override val firstHeight: Int get() = pageTop.height

    override fun reveal(alpha: Float, millis: Int, easing: TimeInterpolator) = pageTop.reveal(alpha, millis, easing)

    override fun settle() = pageTop.settle()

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

    override fun rowsOnScreen(): Map<Any, Int> {
        val listTop = IntArray(2).also { list.getLocationOnScreen(it) }[1]
        return state.layoutInfo.visibleItemsInfo
            .mapNotNull { item -> drawn[item.index]?.let { it.key to listTop + item.offset } }
            .toMap()
    }

    private companion object {
        const val COLUMN = "column"
        const val FOOTER = "footer"
    }
}
