package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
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
    @get:Rule val compose = createEmptyComposeRule()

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

    /**
     * Runs what is queued on the main thread and Compose's frames: the list is laid out. A Compose view is laid out
     * as it is drawn, and Robolectric draws nothing: the test rule lays it out as each frame would.
     */
    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Where [view] starts on the screen, from its top. */
    private fun top(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[1]

    /** The rows of [list] on screen, top first: each one's place among the rows and where it begins on screen. */
    private fun rowsOnScreen(list: RowsList): List<Pair<Int, Int>> =
        list.drawnRowsOnScreen().entries.map { (it.key as Int) to it.value }.sortedBy { it.second }

    /** The Compose root under [view]. */
    private fun composeRoot(view: View): ViewRootForTest? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeRoot(view.getChildAt(it)) }
        else -> null
    }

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
        frame.showDrawnRows(3, BlankRows.of(ROW_DP), kit.dp(2))
        val list = frame.rowsList
        assertNotNull(list)
        assertSame(frame.pullPrices, list.view().parent)
        assertNull("The scroll left the page", frame.scroll.parent)
        assertSame(list.view(), frame.page())
        assertEquals("The column and three rows", 4, list.count())
        idle()
        assertEquals("The column first", 0, list.firstShown())
        assertTrue("The column is in the list", inside(frame.content, list.view()))
        val rows = rowsOnScreen(list)
        assertEquals(listOf(0, 1, 2), rows.map { it.first })
        assertTrue("The rows under the column", rows[0].second >= top(frame.content) + frame.content.height)
        assertEquals("Rows 2dp apart", kit.dp(2), rows[1].second - rows[0].second - kit.dp(ROW_DP))
        val left = IntArray(2).also { list.view().getLocationOnScreen(it) }[0]
        val drawn = UiNodes.tagged(list.view(), BlankRows.TAG)
        assertEquals("12dp at each side", kit.dp(12), drawn[0].left - left)
        assertEquals(kit.dp(12), left + list.view().width - drawn[0].right)
        frame.showDrawnRows(5, BlankRows.of(OTHER_ROW_DP), 0)
        assertSame("A second batch reuses the list", list, frame.rowsList)
        assertEquals(6, list.count())
        idle()
        val again = rowsOnScreen(list)
        assertEquals("The new rows, from the first", 0, again[0].first)
        assertEquals("As tall as the new rows, no gap", kit.dp(OTHER_ROW_DP), again[1].second - again[0].second)
    }

    @Test fun thePullRefreshesPricesOnlyWhenTheListIsAtItsStart() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showDrawnRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        assertFalse("At the start", frame.pullPrices.canChildScrollUp())
        assertTrue(list.canScroll(1))
        list.scrollBy(kit.dp(100))
        idle()
        assertTrue("Scrolled down: the list scrolls back first", frame.pullPrices.canChildScrollUp())
        assertTrue(list.canScroll(-1))
        val firstRow = rowsOnScreen(list).first().first
        assertEquals("The rows shown start at the first item shown", list.firstShown() - 1, firstRow)
        list.showAt(list.count() - 1, 0)
        idle()
        assertEquals("At the end", list.count() - 1, list.lastShown())
        assertFalse(list.canScroll(1))
    }

    /**
     * A finger dragging the list up the page scrolls it, and it goes on after the finger lifts. The page's
     * pull-to-refresh, which the drag passes through, takes no part. The home page is told the list is moving, and
     * that it is at rest once the fling ends.
     */
    @Test fun aListDraggedUpByAFingerScrollsWithoutARefresh() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showDrawnRows(60, BlankRows.of(TALL_ROW_DP), 0)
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
        idle()
        val dragged = list.firstShown()
        assertTrue("The rows follow the finger", dragged > 0)
        assertFalse("No refresh", page.isRefreshing)
        assertFalse("Moving", frame.listIdle())
        assertEquals(listOf("scrolling"), calls.distinct())
        touch(MotionEvent.ACTION_UP, from - DRAG_STEPS * kit.dp(12))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        idle()
        assertTrue("Flung on", list.firstShown() > dragged)
        assertTrue("At rest", frame.listIdle())
        assertFalse("Not a refresh", calls.contains("refresh"))
    }

    /** Runs what is due over a second: a list gliding to a place gets there. */
    private fun glide() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        idle()
    }

    /** [view] is whole within [list]'s bounds on the screen. */
    private fun whole(view: View, list: View) =
        top(view) >= top(list) && top(view) + view.height <= top(list) + list.height

    /**
     * A view in the column asking to be seen (a field taking focus) has the list scrolled until it is whole on screen:
     * up when it is below the list's bottom, down when it is above the list's top.
     */
    @Test fun aViewInTheColumnAskingToBeSeenIsScrolledOnScreen() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.content.addView(row("tall").apply { height = kit.dp(600) })
        val field = row("field").apply { height = kit.dp(40) }
        frame.content.addView(field)
        frame.showDrawnRows(30, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList.view()
        assertTrue("Below the list's bottom", top(field) >= top(list) + list.height)
        field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), false)
        glide()
        assertTrue("Brought up", whole(field, list))
        frame.rowsList.scrollBy(top(field) - top(list) + kit.dp(20))
        idle()
        assertTrue("Its top above the list's top", top(field) < top(list) && top(field) + field.height > top(list))
        field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), false)
        glide()
        assertTrue("Brought down", whole(field, list))
    }

    /**
     * A row cut by the list's bottom taking focus (as a coin row does from a keyboard) has the list scrolled until it
     * is whole on screen.
     */
    @Test fun aRowTakingFocusIsScrolledOnScreen() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showDrawnRows(30, BlankRows.focusable(FOCUS_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        val bottom = top(list.view()) + list.view().height
        val (cut, cutTop) = rowsOnScreen(list).first { it.second + kit.dp(FOCUS_ROW_DP) > bottom }
        val root = composeRoot(list.view())!!
        val row = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).first {
            it.config.getOrNull(SemanticsProperties.TestTag) == BlankRows.TAG &&
                UiNodes.onScreen(root, it.boundsInRoot).top == cutTop
        }
        row.config[SemanticsActions.RequestFocus].action!!.invoke()
        glide()
        val now = rowsOnScreen(list).first { it.first == cut }.second
        assertTrue("Brought up", now >= top(list.view()) && now + kit.dp(FOCUS_ROW_DP) <= bottom)
        assertTrue("The list moved", list.firstShown() > 0 || list.firstTop() < 0)
    }

    /** The column scrolled off the list and back is in the list again: its item is made anew with it. */
    @Test fun theColumnScrolledAwayAndBackIsInTheListAgain() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        val title = row("title")
        frame.content.addView(title)
        frame.showDrawnRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        list.showAt(list.count() - 1, 0)
        idle()
        assertFalse("Scrolled away", title.isAttachedToWindow)
        list.showAt(0, 0)
        idle()
        assertTrue("Back", title.isAttachedToWindow && inside(title, list.view()))
    }

    /** A view in the column asking to be seen at once is scrolled on screen there and then, without gliding. */
    @Test fun aViewInTheColumnAskingToBeSeenAtOnceIsScrolledThereAndThen() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.content.addView(row("tall").apply { height = kit.dp(600) })
        val field = row("field").apply { height = kit.dp(40) }
        frame.content.addView(field)
        frame.showDrawnRows(30, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList.view()
        assertTrue("Below the list's bottom", top(field) >= top(list) + list.height)
        field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), true)
        assertTrue("Moved at once", frame.rowsList.firstShown() > 0 || frame.rowsList.firstTop() < 0)
        idle()
        assertTrue("Whole", whole(field, list))
    }

    /** A view taller than the list asking to be seen has its top brought to the list's top, as a ScrollView does. */
    @Test fun aViewTallerThanTheListAskingToBeSeenShowsItsTop() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.content.addView(row("tall").apply { height = kit.dp(600) })
        val taller = row("taller").apply { height = kit.dp(900) }
        frame.content.addView(taller)
        frame.showDrawnRows(30, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList.view()
        assertTrue("Taller than the list", taller.height > list.height)
        assertTrue("Below it", top(taller) > top(list) + list.height)
        taller.requestRectangleOnScreen(Rect(0, 0, taller.width, taller.height), false)
        glide()
        assertEquals("Its top at the list's top", top(list), top(taller))
    }

    /** Asked to glide to an item, the list gets there with it at its top. */
    @Test fun aListGlidesToAnItem() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showDrawnRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        list.glideTo(30)
        glide()
        assertEquals(30, list.firstShown())
        assertEquals(0, list.firstTop())
    }

    @Test fun onlyTheHomeListReportsScrollingAndANewListStartsAtRest() {
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        frame.showDrawnRows(2, BlankRows.of(ROW_DP), 0)
        val earlier = frame.rowsList
        frame.scrollStateChanged(earlier, true)
        assertFalse(frame.listIdle())
        assertEquals(listOf("scrolling"), calls)
        frame.scrollStateChanged(earlier, false)
        assertTrue("Stopped", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        frame.showDrawnRows(2, BlankRows.of(ROW_DP), 0)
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

        /** Heights of the rows in the lists: about a coin row's, another, and rows of a long list. */
        const val ROW_DP = 40
        const val OTHER_ROW_DP = 30
        const val TALL_ROW_DP = 48
        const val FOCUS_ROW_DP = 50
    }
}
