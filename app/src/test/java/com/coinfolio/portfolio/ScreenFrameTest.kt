package com.coinfolio.portfolio

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.time.Duration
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Each render gets a fresh page in one shell; a page can trade its scroll for a list or a Compose page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScreenFrameTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(theme) }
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

    /** Runs what is queued on the main thread: the list is laid out. */
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Where [view] starts on the screen, from its top. */
    private fun top(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[1]

    /** [view] is [parent] or inside it. */
    private fun inside(view: View, parent: View): Boolean =
        view === parent || (view.parent as? View)?.let { inside(it, parent) } == true

    @Test fun aPageIsAScrollingColumnWithTheMarginsAndPullItAskedFor() {
        assertNull("Nothing was drawn before", frame.begin(theme, true, false))
        assertSame(frame.screenRoot, frame.scroll.parent)
        assertSame(frame.scroll, frame.content.parent)
        assertEquals(kit.dp(16), frame.content.paddingLeft)
        assertEquals(kit.dp(24), frame.content.paddingBottom)
        assertNull(frame.pullPrices)
        assertSame(frame.scroll, frame.page())
        val first = frame.screenRoot
        assertSame("The previous page is handed back to be replaced", first, frame.begin(theme, false, true))
        assertEquals(kit.dp(12), frame.content.paddingLeft)
        assertSame(frame.pullPrices, frame.scroll.parent)
        assertSame(frame.screenRoot, frame.pullPrices.parent)
    }

    @Test fun pullingTheHomePageRefreshesPricesAndStopsTheSpinner() {
        frame.begin(theme, false, true)
        frame.pullPrices.isRefreshing = true
        val listener = SwipeRefreshLayout::class.java.getDeclaredField("mListener")
            .apply { isAccessible = true }.get(frame.pullPrices) as SwipeRefreshLayout.OnRefreshListener
        listener.onRefresh()
        assertEquals(listOf("refresh"), calls)
        assertFalse(frame.pullPrices.isRefreshing)
    }

    @Test fun theShellIsMadeOnceAndEachPageReplacesTheLastAboveTheTabs() {
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        val shell = frame.appShell
        assertSame(shell, (activity.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0))
        assertEquals(2, shell.childCount)
        assertSame(frame.screenRoot, shell.getChildAt(0))
        assertSame(frame.bottomNavigation, shell.getChildAt(1))
        assertEquals(View.VISIBLE, frame.bottomNavigation.visibility)
        frame.attach(frame.begin(theme, false, false), theme, false, null)
        assertSame(shell, frame.appShell)
        assertEquals("The old page is gone", 2, shell.childCount)
        assertSame(frame.screenRoot, shell.getChildAt(0))
        assertEquals(View.GONE, frame.bottomNavigation.visibility)
    }

    @Test fun rowsReplaceTheScrollAndTheColumnBecomesTheListHeader() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.content.addView(row("header"))
        frame.showRows(3, { row("row $it") }, kit.dp(2))
        val list = frame.rowsList
        assertNotNull(list)
        assertSame(frame.pullPrices, list.view().parent)
        assertNull("The scroll left the page", frame.scroll.parent)
        assertSame(list.view(), frame.page())
        assertEquals("The column and three rows", 4, list.count())
        idle()
        assertEquals("The column first", 0, list.firstShown())
        assertTrue("The column is in the list", inside(frame.content, list.view()))
        val rows = list.rowsShown()
        assertEquals(listOf("row 0", "row 1", "row 2"), rows.map { (it as TextView).text.toString() })
        assertTrue("The rows under the column", top(rows[0]) >= top(frame.content) + frame.content.height)
        assertEquals("Rows 2dp apart", kit.dp(2), top(rows[1]) - top(rows[0]) - rows[0].height)
        assertEquals("12dp at each side", kit.dp(12), rows[0].left - list.view().left)
        frame.showRows(5, { row("again $it") }, 0)
        assertSame("A second batch reuses the list", list, frame.rowsList)
        assertEquals(6, list.count())
        idle()
        val again = list.rowsShown()
        assertEquals("again 0", (again[0] as TextView).text.toString())
        assertEquals("No gap", 0, top(again[1]) - top(again[0]) - again[0].height)
    }

    @Test fun thePullRefreshesPricesOnlyWhenTheListIsAtItsStart() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(60, { row("row $it").apply { height = kit.dp(48) } }, 0)
        idle()
        val list = frame.rowsList
        assertFalse("At the start", frame.pullPrices.canChildScrollUp())
        assertTrue(list.canScroll(1))
        list.scrollBy(kit.dp(100))
        idle()
        assertTrue("Scrolled down: the list scrolls back first", frame.pullPrices.canChildScrollUp())
        assertTrue(list.canScroll(-1))
        list.showAt(list.count() - 1, 0)
        idle()
        assertEquals("At the end", list.count() - 1, list.lastShown())
        assertFalse(list.canScroll(1))
    }

    /**
     * A finger dragging the list up the page scrolls it, and it goes on after the finger lifts. The page's
     * pull-to-refresh, which the drag passes through, takes no part.
     */
    @Test fun aListDraggedUpByAFingerScrollsWithoutARefresh() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(60, { row("row $it").apply { height = kit.dp(48) } }, 0)
        idle()
        val list = frame.rowsList
        val page = frame.pullPrices
        val x = page.width / 2f
        val from = page.height * 3 / 4f
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            page.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, from)
        for (step in 1..DRAG_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAG_STEP_MS))
            touch(MotionEvent.ACTION_MOVE, from - step * kit.dp(12))
        }
        val dragged = list.firstShown()
        assertTrue("The rows follow the finger", dragged > 0)
        assertFalse("No refresh", page.isRefreshing)
        touch(MotionEvent.ACTION_UP, from - DRAG_STEPS * kit.dp(12))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertTrue("Flung on", list.firstShown() > dragged)
        assertFalse("Not a refresh", calls.contains("refresh"))
    }

    @Test fun onlyTheHomeListReportsScrollingAndANewListStartsAtRest() {
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        frame.showRows(2, { row("$it") }, 0)
        val earlier = frame.rowsList
        frame.scrollStateChanged(earlier, true)
        assertFalse(frame.listIdle())
        assertEquals(listOf("scrolling"), calls)
        frame.scrollStateChanged(earlier, false)
        assertTrue("Stopped", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        frame.showRows(2, { row("$it") }, 0)
        assertTrue("A new list starts at rest", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        assertTrue("A list from an earlier page is ignored", frame.listIdle())
        home = false
        frame.scrollStateChanged(frame.rowsList, true)
        assertTrue("Off the home page the state is not tracked", frame.listIdle())
        assertEquals(2, calls.size)
    }

    @Test fun aComposePageTakesTheScrollPlaceAndLeavesItsOldParent() {
        frame.attach(frame.begin(theme, true, false), theme, true, "purchases")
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

    private companion object {
        const val DRAG_STEPS = 10
        const val DRAG_STEP_MS = 10L
    }
}
