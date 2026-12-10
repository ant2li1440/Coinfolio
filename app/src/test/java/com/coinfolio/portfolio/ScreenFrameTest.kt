package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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

/** Each render gets a fresh page in one shell; on it goes a list of rows or a page drawn by Compose. */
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
        list.rowsOnScreen().entries.map { (it.key as Int) to it.value }.sortedBy { it.second }

    /** The Compose root under [view]. */
    private fun composeRoot(view: View): ViewRootForTest? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeRoot(view.getChildAt(it)) }
        else -> null
    }

    @Test fun aPageHasTheMarginsAndPullItAskedFor() {
        assertNull("Nothing was drawn before", frame.begin(theme, true, false))
        assertEquals(Rect(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(24)), frame.padding())
        assertNull(frame.pullPrices)
        assertEquals("Nothing on the page yet", 0, frame.screenRoot.childCount)
        assertNull(frame.page())
        val first = frame.screenRoot
        assertSame("The previous page is handed back to be replaced", first, frame.begin(theme, false, true))
        assertEquals(Rect(kit.dp(12), kit.dp(4), kit.dp(12), kit.dp(8)), frame.padding())
        assertSame(frame.screenRoot, frame.pullPrices.parent)
        assertNull(frame.page())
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

    @Test fun rowsGoOnThePageAndThePagesPartsAreOnTopOfTheList() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(3, BlankRows.of(ROW_DP), kit.dp(2))
        frame.showRowsTop(listOf(BlankPart(ROW_DP, HEADER)))
        val list = frame.rowsList
        assertNotNull(list)
        assertSame(frame.pullPrices, list.view().parent)
        assertSame(list.view(), frame.page())
        assertSame("The list reveals its first part", list, frame.composeTop())
        assertEquals("The parts and three rows", 4, list.count())
        idle()
        assertEquals("The parts first", 0, list.firstShown())
        val header = UiNodes.tagged(list.view(), HEADER).single()
        val left = IntArray(2).also { list.view().getLocationOnScreen(it) }[0]
        assertEquals("Within the column's margins", left + frame.padding().left, header.left)
        assertEquals("Under the column's top margin", top(list.view()) + frame.padding().top, header.top)
        val rows = rowsOnScreen(list)
        assertEquals(listOf(0, 1, 2), rows.map { it.first })
        assertEquals(
            "The rows under the parts and the column's bottom margin",
            header.bottom + frame.padding().bottom,
            rows[0].second,
        )
        assertEquals("Rows 2dp apart", kit.dp(2), rows[1].second - rows[0].second - kit.dp(ROW_DP))
        val drawn = UiNodes.tagged(list.view(), BlankRows.TAG)
        assertEquals("12dp at each side", kit.dp(12), drawn[0].left - left)
        assertEquals(kit.dp(12), left + list.view().width - drawn[0].right)
        frame.showRows(5, BlankRows.of(OTHER_ROW_DP), 0)
        assertSame("A second batch reuses the list", list, frame.rowsList)
        assertEquals(6, list.count())
        idle()
        val again = rowsOnScreen(list)
        assertEquals("The new rows, from the first", 0, again[0].first)
        assertEquals("As tall as the new rows, no gap", kit.dp(OTHER_ROW_DP), again[1].second - again[0].second)
    }

    @Test fun thePullRefreshesPricesOnlyWhenTheListIsAtItsStart() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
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

    /** On a page drawn as one Compose view the pull refreshes prices only when the page is at its top. */
    @Test fun thePullRefreshesPricesOnlyWhenTheComposePageIsAtItsTop() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(TALLER_PART_DP, HEADER), BlankPart(TALLER_PART_DP, FIELD)), false, 0)
        idle()
        assertSame(frame.pullPrices, frame.column.parent)
        assertFalse("At the top", frame.pullPrices.canChildScrollUp())
        frame.columnScroll()!!.dispatchRawDelta(kit.dp(100).toFloat())
        idle()
        assertTrue("Scrolled down: the page scrolls back first", frame.pullPrices.canChildScrollUp())
    }

    /**
     * A finger dragging the list up the page scrolls it, and it goes on after the finger lifts. The page's
     * pull-to-refresh, which the drag passes through, takes no part. The home page is told the list is moving, and
     * that it is at rest once the fling ends.
     */
    @Test fun aListDraggedUpByAFingerScrollsWithoutARefresh() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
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

    /** [bounds] are whole within [list]'s bounds on the screen. */
    private fun whole(bounds: Rect, list: View) = bounds.top >= top(list) && bounds.bottom <= top(list) + list.height

    /** Where the part tagged [tag] is on screen, all of it, also what is out of sight. */
    private fun at(tag: String) = UiNodes.tagged(frame.rowsList.view(), tag, whole = true).single()

    /**
     * A part on top of the list asking to be seen (a field taking the cursor) has the list scrolled until it is whole
     * on screen: up when it is below the list's bottom, down when it is above the list's top.
     */
    @Test fun aPartAskingToBeSeenIsScrolledOnScreen() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        val field = AskingPart(FIELD_DP, FIELD)
        frame.showRows(30, BlankRows.of(TALL_ROW_DP), 0)
        frame.showRowsTop(listOf(BlankPart(TALL_PART_DP, HEADER), field))
        idle()
        val list = frame.rowsList.view()
        assertTrue("Below the list's bottom", at(FIELD).top >= top(list) + list.height)
        field.ask()
        glide()
        assertTrue("Brought up", whole(at(FIELD), list))
        frame.rowsList.scrollBy(at(FIELD).top - top(list) + kit.dp(20))
        idle()
        assertTrue("Its top above the list's top", at(FIELD).top < top(list) && at(FIELD).bottom > top(list))
        field.ask()
        glide()
        assertTrue("Brought down", whole(at(FIELD), list))
    }

    /** A part taller than the list asking to be seen has its top brought to the list's top, as a ScrollView does. */
    @Test fun aPartTallerThanTheListAskingToBeSeenShowsItsTop() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        val taller = AskingPart(TALLER_PART_DP, FIELD)
        frame.showRows(30, BlankRows.of(TALL_ROW_DP), 0)
        frame.showRowsTop(listOf(BlankPart(TALL_PART_DP, HEADER), taller))
        idle()
        val list = frame.rowsList.view()
        assertTrue("Taller than the list", at(FIELD).height() > list.height)
        assertTrue("Below it", at(FIELD).top > top(list) + list.height)
        taller.ask()
        glide()
        assertEquals("Its top at the list's top", top(list), at(FIELD).top)
    }

    /**
     * A row cut by the list's bottom taking focus (as a coin row does from a keyboard) has the list scrolled until it
     * is whole on screen.
     */
    @Test fun aRowTakingFocusIsScrolledOnScreen() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(30, BlankRows.focusable(FOCUS_ROW_DP), 0)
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

    /** The parts scrolled off the list and back are in the list again: their item is made anew with them. */
    @Test fun thePartsScrolledAwayAndBackAreInTheListAgain() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
        frame.showRowsTop(listOf(BlankPart(ROW_DP, HEADER)))
        idle()
        val list = frame.rowsList
        list.showAt(list.count() - 1, 0)
        idle()
        assertTrue("Scrolled away", UiNodes.tagged(list.view(), HEADER).isEmpty())
        list.showAt(0, 0)
        idle()
        assertEquals("Back", 1, UiNodes.tagged(list.view(), HEADER).size)
    }

    /** Asked to glide to an item, the list gets there with it at its top. */
    @Test fun aListGlidesToAnItem() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        list.glideTo(30)
        glide()
        assertEquals(30, list.firstShown())
        assertEquals(0, list.firstTop())
    }

    @Test fun onlyTheHomeListReportsScrollingAndANewListStartsAtRest() {
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        frame.showRows(2, BlankRows.of(ROW_DP), 0)
        val earlier = frame.rowsList
        frame.scrollStateChanged(earlier, true)
        assertFalse(frame.listIdle())
        assertEquals(listOf("scrolling"), calls)
        frame.scrollStateChanged(earlier, false)
        assertTrue("Stopped", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        frame.attach(frame.begin(theme, false, false), theme, true, "portfolio")
        frame.showRows(2, BlankRows.of(ROW_DP), 0)
        assertTrue("A new list starts at rest", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        assertTrue("A list from an earlier page is ignored", frame.listIdle())
        home = false
        frame.scrollStateChanged(frame.rowsList, true)
        assertTrue("Off the home page the state is not tracked", frame.listIdle())
        assertEquals(2, calls.size)
    }

    @Test fun aComposePageGoesOnThePageAndLeavesItsOldParent() {
        frame.attach(frame.begin(theme, true, false), theme, true, "purchases")
        val page = LinearLayout(activity)
        LinearLayout(activity).addView(page)
        frame.showComposePage(page, null)
        assertSame(frame.screenRoot, page.parent)
        assertSame(page, frame.page())
        assertEquals(1, frame.screenRoot.childCount)
        assertNull(frame.rowsList)
        val next = LinearLayout(activity)
        frame.showComposePage(next, null)
        assertNull("The first page left", page.parent)
        assertSame(frame.screenRoot, next.parent)
        assertEquals(1, frame.screenRoot.childCount)
    }

    /** A portfolio grown long: the list takes the place of the page drawn as one Compose view, with its parts. */
    @Test fun aListTakesThePlaceOfTheComposePage() {
        frame.attach(frame.begin(theme, false, true), theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        val column = frame.column
        frame.showRows(3, BlankRows.of(ROW_DP), 0)
        assertNull("The page left", column.parent)
        assertSame(frame.pullPrices, frame.rowsList.view().parent)
        assertNull(frame.column)
        assertSame(frame.rowsList.view(), frame.page())
        idle()
        assertEquals("The page's parts are on top of the list", 1, UiNodes.tagged(frame.rowsList.view(), HEADER).size)
    }

    private companion object {
        const val DRAG_STEPS = 10
        const val DRAG_STEP_MS = 10L

        /** Heights of the rows in the lists: about a coin row's, another, and rows of a long list. */
        const val ROW_DP = 40
        const val OTHER_ROW_DP = 30
        const val TALL_ROW_DP = 48
        const val FOCUS_ROW_DP = 50

        /** The tags of the parts on top of a list: a heading and a field, 40dp tall; tall parts to scroll past. */
        const val HEADER = "header"
        const val FIELD = "field"
        const val FIELD_DP = 40
        const val TALL_PART_DP = 600
        const val TALLER_PART_DP = 900
    }
}
