package com.coinfolio.portfolio

import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each render gets a fresh page in one shell; a page can trade its scroll for a list or a Compose page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScreenFrameTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val palette = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(palette) }
    private val calls = mutableListOf<String>()
    private var home = true
    private val frame = ScreenFrame(activity, kit, motion, object : ScreenFrame.Host {
        override fun navigate(section: String) { calls += "navigate $section" }
        override fun addPurchase() { calls += "add" }
        override fun refreshPrices() { calls += "refresh" }
        override fun home() = home
        override fun scrolling() { calls += "scrolling" }
    })

    private fun row(text: String) = TextView(activity).apply { this.text = text }

    @Test fun aPageIsAScrollingColumnWithTheMarginsAndPullItAskedFor() {
        assertNull("Nothing was drawn before", frame.begin(palette, true, false))
        assertSame(frame.screenRoot, frame.scroll.parent)
        assertSame(frame.scroll, frame.content.parent)
        assertEquals(kit.dp(16), frame.content.paddingLeft)
        assertEquals(kit.dp(24), frame.content.paddingBottom)
        assertNull(frame.pullPrices)
        assertSame(frame.scroll, frame.page())
        val first = frame.screenRoot
        assertSame("The previous page is handed back to be replaced", first, frame.begin(palette, false, true))
        assertEquals(kit.dp(12), frame.content.paddingLeft)
        assertSame(frame.pullPrices, frame.scroll.parent)
        assertSame(frame.screenRoot, frame.pullPrices.parent)
    }

    @Test fun pullingTheHomePageRefreshesPricesAndStopsTheSpinner() {
        frame.begin(palette, false, true)
        frame.pullPrices.isRefreshing = true
        val listener = SwipeRefreshLayout::class.java.getDeclaredField("mListener")
            .apply { isAccessible = true }.get(frame.pullPrices) as SwipeRefreshLayout.OnRefreshListener
        listener.onRefresh()
        assertEquals(listOf("refresh"), calls)
        assertFalse(frame.pullPrices.isRefreshing)
    }

    @Test fun theShellIsMadeOnceAndEachPageReplacesTheLastAboveTheTabs() {
        frame.attach(frame.begin(palette, false, false), palette, true, "portfolio")
        val shell = frame.appShell
        assertSame(shell, (activity.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0))
        assertEquals(2, shell.childCount)
        assertSame(frame.screenRoot, shell.getChildAt(0))
        assertSame(frame.bottomNavigation, shell.getChildAt(1))
        assertEquals(View.VISIBLE, frame.bottomNavigation.visibility)
        frame.attach(frame.begin(palette, false, false), palette, false, null)
        assertSame(shell, frame.appShell)
        assertEquals("The old page is gone", 2, shell.childCount)
        assertSame(frame.screenRoot, shell.getChildAt(0))
        assertEquals(View.GONE, frame.bottomNavigation.visibility)
    }

    @Test fun rowsReplaceTheScrollAndTheColumnBecomesTheListHeader() {
        frame.attach(frame.begin(palette, false, true), palette, true, "portfolio")
        frame.content.addView(row("header"))
        frame.showRows(3, { row("row $it") }, kit.dp(2))
        val list = frame.rowsList
        assertNotNull(list)
        assertSame(frame.pullPrices, list.parent)
        assertNull("The scroll left the page", frame.scroll.parent)
        assertSame(list, frame.page())
        assertEquals(1, list.headerViewsCount)
        assertEquals(4, list.adapter.count)
        val slot = list.adapter.getView(1, null, list) as ViewGroup
        assertEquals("row 0", (slot.getChildAt(0) as TextView).text)
        assertEquals(kit.dp(2), slot.paddingBottom)
        frame.showRows(5, { row("again $it") }, 0)
        assertSame("A second batch reuses the list", list, frame.rowsList)
        assertEquals(6, list.adapter.count)
    }

    @Test fun onlyTheHomeListReportsScrollingAndANewListStartsAtRest() {
        frame.attach(frame.begin(palette, false, false), palette, true, "portfolio")
        frame.showRows(2, { row("$it") }, 0)
        val listener = AbsListView::class.java.getDeclaredField("mOnScrollListener")
            .apply { isAccessible = true }.get(frame.rowsList) as AbsListView.OnScrollListener
        listener.onScrollStateChanged(frame.rowsList, AbsListView.OnScrollListener.SCROLL_STATE_FLING)
        assertFalse(frame.listIdle())
        assertEquals(listOf("scrolling"), calls)
        frame.attach(frame.begin(palette, false, false), palette, true, "portfolio")
        home = false
        frame.showRows(2, { row("$it") }, 0)
        assertTrue(frame.listIdle())
        val other = AbsListView::class.java.getDeclaredField("mOnScrollListener")
            .apply { isAccessible = true }.get(frame.rowsList) as AbsListView.OnScrollListener
        other.onScrollStateChanged(frame.rowsList, AbsListView.OnScrollListener.SCROLL_STATE_FLING)
        assertTrue("Off the home page the state is not tracked", frame.listIdle())
        assertEquals(1, calls.size)
    }

    @Test fun aComposePageTakesTheScrollPlaceAndLeavesItsOldParent() {
        frame.attach(frame.begin(palette, true, false), palette, true, "purchases")
        val page = LinearLayout(activity)
        LinearLayout(activity).addView(page)
        frame.showComposePage(page)
        assertSame(frame.screenRoot, page.parent)
        assertNull(frame.scroll.parent)
        assertNull("The column waits to be put into the page", frame.content.parent)
        assertSame(page, frame.page())
        assertEquals(1, frame.screenRoot.childCount)
        assertNull(frame.rowsList)
    }
}
