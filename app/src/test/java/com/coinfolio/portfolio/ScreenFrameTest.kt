package com.coinfolio.portfolio

import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.kit.PAGE_TAG
import com.coinfolio.portfolio.ui.kit.PageContent
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.nav.BottomBar
import com.coinfolio.portfolio.ui.nav.PageRoute
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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

/**
 * Each render begins a fresh page in one shell, drawn by the same Compose view: it shows the page's parts, a list of
 * rows or the purchases, and on the home page it is pulled to refresh prices.
 */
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
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Where [view] starts on the screen, from its top. */
    private fun top(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[1]

    /** The rows of [list] on screen, top first: each one's place among the rows and where it begins on screen. */
    private fun rowsOnScreen(list: RowsList): List<Pair<Int, Int>> =
        list.rowsOnScreen().entries.map { (it.key as Int) to it.value }.sortedBy { it.second }

    /**
     * A finger pulling [page] down by [px] from a quarter of its height and lifting, then what is due over a second:
     * a pull far enough has the page let go.
     */
    private fun pull(page: View, px: Int) {
        val x = page.width / 2f
        val from = page.height / 4f
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            page.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, from)
        for (step in 1..DRAG_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAG_STEP_MS))
            touch(MotionEvent.ACTION_MOVE, from + step * px / DRAG_STEPS)
        }
        touch(MotionEvent.ACTION_UP, from + px)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        idle()
    }

    /** The Compose root under [view]. */
    private fun composeRoot(view: View): ViewRootForTest? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeRoot(view.getChildAt(it)) }
        else -> null
    }

    @Test fun aPageHasTheMarginsAndPullItAskedFor() {
        assertEquals("No page before the first", 0, frame.screens)
        frame.begin(theme, true, false, PageRoute.START)
        assertEquals(1, frame.screens)
        assertEquals(Rect(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(24)), frame.padding())
        assertFalse(frame.pageView.pulls)
        assertNull("Nothing on the page yet", frame.pageView.content)
        assertNull(frame.page())
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        val view = frame.pageView
        frame.begin(theme, false, true, PageRoute.START)
        assertEquals("A new page", 2, frame.screens)
        assertSame("Drawn by the same view", view, frame.pageView)
        assertEquals(Rect(kit.dp(12), kit.dp(4), kit.dp(12), kit.dp(8)), frame.padding())
        assertTrue(frame.pageView.pulls)
        assertNull("Nothing of the page before is shown", frame.pageView.content)
        assertNull(frame.page())
    }

    /** Each page is drawn afresh, remembering nothing of the page before it, though drawn by the same view. */
    @Test fun eachPageIsDrawnAfresh() {
        val made = intArrayOf(0)
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(Remembering(made)), false, 0)
        idle()
        assertEquals(1, made[0])
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(Remembering(made)), false, 0)
        idle()
        assertEquals("The new page's part remembered nothing", 2, made[0])
    }

    /** A part of a page that counts in [made] each time it is drawn afresh: what it remembers is made anew. */
    private class Remembering(private val made: IntArray) : PagePart {
        @Composable
        override fun Content() {
            remember { made[0]++ }
            Box(Modifier.fillMaxWidth().height(ROW_DP.dp))
        }
    }

    /** A page without the pull after the home page, drawn by the same view, is not pulled. */
    @Test fun onlyThePageThatAsksForThePullIsPulled() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        idle()
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "analytics")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        idle()
        pull(frame.pageView, kit.dp(PULL_DP))
        assertEquals(emptyList<String>(), calls)
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        idle()
        pull(frame.pageView, kit.dp(PULL_DP))
        assertEquals(listOf("refresh"), calls)
    }

    /** A finger pulling the home page down from its top far enough refreshes the prices as it lifts. */
    @Test fun aPullFromTheTopOfTheHomePageRefreshesPrices() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        idle()
        pull(frame.pageView, kit.dp(PULL_DP))
        assertEquals(listOf("refresh"), calls)
        pull(frame.pageView, kit.dp(PULL_DP))
        assertEquals("The spinner went back: the page is pulled again", listOf("refresh", "refresh"), calls)
    }

    /** A page without the pull (any but the home page) pulled down refreshes nothing. */
    @Test fun aPageWithoutThePullRefreshesNothing() {
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "analytics")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        idle()
        pull(frame.pageView, kit.dp(PULL_DP))
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun theShellIsMadeOnceWithThePageAboveTheTabs() {
        frame.begin(theme, false, false, PageRoute.START)
        assertNull("No shell before the page is shown", frame.shell())
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        val shell = frame.shell()
        assertSame("The page's view is the shell", frame.pageView, shell)
        assertSame(shell, (activity.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0))
        idle()
        val page = UiNodes.tagged(shell, PAGE_TAG).single()
        val tabs = UiNodes.tagged(shell, BottomBar.TAG).single()
        // Inside the room the system bars take.
        val top = top(shell) + shell.clearOf.top
        val bottom = top(shell) + shell.height - shell.clearOf.bottom
        assertEquals("The page from the top", top, page.top)
        assertEquals("The tabs 3dp under the page", page.bottom + kit.dp(3), tabs.top)
        assertEquals("66dp high", kit.dp(66), tabs.height())
        assertEquals("6dp over the bottom", bottom - kit.dp(6), tabs.bottom)
        assertEquals("12dp from each side", page.width() - 2 * kit.dp(12), tabs.width())
        assertEquals(page.left + kit.dp(12), tabs.left)
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, false, null)
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        idle()
        assertSame(shell, frame.shell())
        assertSame("The same view, showing the next page", frame.pageView, shell)
        assertEquals("No tabs", emptyList<Rect>(), UiNodes.tagged(shell, BottomBar.TAG))
        val alone = UiNodes.tagged(shell, PAGE_TAG).single()
        assertEquals("The page is all of the view", Rect(page.left, top, page.right, bottom), alone)
    }

    @Test fun thePageAndTheTabsKeepClearOfTheSystemBarsTheWindowTellsOf() {
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        val shell = frame.shell()!!
        idle()
        val whole = UiNodes.tagged(shell, PAGE_TAG).single()
        fun bars(side: Int, top: Int, bottom: Int) {
            val room = Insets.of(kit.dp(side), kit.dp(top), kit.dp(side), kit.dp(bottom))
            shell.dispatchApplyWindowInsets(WindowInsets.Builder().setSystemWindowInsets(room).build())
            idle()
        }
        bars(SIDE_BAR_DP, STATUS_BAR_DP, NAVIGATION_BAR_DP)
        val at = IntArray(2).also { shell.getLocationOnScreen(it) }
        val page = UiNodes.tagged(shell, PAGE_TAG).single()
        val tabs = UiNodes.tagged(shell, BottomBar.TAG).single()
        assertEquals("Under the status bar", at[1] + kit.dp(STATUS_BAR_DP), page.top)
        assertEquals("Clear of the bar at the start", at[0] + kit.dp(SIDE_BAR_DP), page.left)
        assertEquals("and at the end", at[0] + shell.width - kit.dp(SIDE_BAR_DP), page.right)
        assertEquals(
            "The tabs 6dp over the navigation bar",
            at[1] + shell.height - kit.dp(NAVIGATION_BAR_DP) - kit.dp(6),
            tabs.bottom,
        )
        assertEquals("12dp in from the bars at each side", page.left + kit.dp(12), tabs.left)
        bars(0, 0, 0)
        assertEquals("No bars, all of the view again", whole, UiNodes.tagged(shell, PAGE_TAG).single())
    }

    @Test fun rowsGoOnThePageAndThePagesPartsAreOnTopOfTheList() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(3, BlankRows.of(ROW_DP), kit.dp(2))
        frame.showRowsTop(listOf(BlankPart(ROW_DP, HEADER)))
        val list = frame.rowsList
        assertNotNull(list)
        assertSame("The page shows the list", list, frame.pageView.content)
        assertSame(frame.pageView, list.view())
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

    /** On a list the pull refreshes prices only at the list's start: scrolled down, the list scrolls back first. */
    @Test fun thePullRefreshesPricesOnlyWhenTheListIsAtItsStart() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        assertTrue(list.canScroll(1))
        list.scrollBy(kit.dp(FAR_DP))
        idle()
        assertTrue(list.canScroll(-1))
        val firstRow = rowsOnScreen(list).first().first
        assertEquals("The rows shown start at the first item shown", list.firstShown() - 1, firstRow)
        val scrolled = list.firstShown()
        pull(frame.pageView, kit.dp(PULL_DP))
        assertTrue("Scrolled down: the list scrolls back", list.firstShown() < scrolled)
        assertFalse("No refresh", calls.contains("refresh"))
        list.showAt(0, 0)
        idle()
        pull(frame.pageView, kit.dp(PULL_DP))
        assertTrue("At the start: a refresh", calls.contains("refresh"))
        list.showAt(list.count() - 1, 0)
        idle()
        assertEquals("At the end", list.count() - 1, list.lastShown())
        assertFalse(list.canScroll(1))
    }

    /** On a page showing its parts the pull refreshes prices only when the page is at its top. */
    @Test fun thePullRefreshesPricesOnlyWhenThePageIsAtItsTop() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(TALLER_PART_DP, HEADER), BlankPart(TALLER_PART_DP, FIELD)), false, 0)
        idle()
        assertSame("The page shows its parts", frame.column, frame.pageView.content)
        frame.columnScroll()!!.dispatchRawDelta(kit.dp(FAR_DP).toFloat())
        idle()
        val scrolled = frame.columnScroll()!!.value
        pull(frame.pageView, kit.dp(PULL_DP))
        assertTrue("Scrolled down: the page scrolls back", frame.columnScroll()!!.value < scrolled)
        assertFalse("No refresh", calls.contains("refresh"))
    }

    /**
     * A finger dragging the list up the page scrolls it, and it goes on after the finger lifts. The page's
     * pull-to-refresh, which the drag passes through, takes no part. The home page is told the list is moving, and
     * that it is at rest once the fling ends.
     */
    @Test fun aListDraggedUpByAFingerScrollsWithoutARefresh() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        val page = frame.pageView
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
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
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
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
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
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(30, BlankRows.focusable(FOCUS_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        // Where the page ends, over the tabs.
        val bottom = UiNodes.tagged(list.view(), PAGE_TAG).single().bottom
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
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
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
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(60, BlankRows.of(TALL_ROW_DP), 0)
        idle()
        val list = frame.rowsList
        list.glideTo(30)
        glide()
        assertEquals(30, list.firstShown())
        assertEquals(0, list.firstTop())
    }

    @Test fun onlyTheHomeListReportsScrollingAndANewListStartsAtRest() {
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(2, BlankRows.of(ROW_DP), 0)
        val earlier = frame.rowsList
        frame.scrollStateChanged(earlier, true)
        assertFalse(frame.listIdle())
        assertEquals(listOf("scrolling"), calls)
        frame.scrollStateChanged(earlier, false)
        assertTrue("Stopped", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showRows(2, BlankRows.of(ROW_DP), 0)
        assertTrue("A new list starts at rest", frame.listIdle())
        frame.scrollStateChanged(earlier, true)
        assertTrue("A list from an earlier page is ignored", frame.listIdle())
        home = false
        frame.scrollStateChanged(frame.rowsList, true)
        assertTrue("Off the home page the state is not tracked", frame.listIdle())
        assertEquals(2, calls.size)
    }

    @Test fun aPageShowsWhatItIsGivenInPlaceOfWhatItShowed() {
        frame.begin(theme, true, false, PageRoute.START)
        frame.attach(theme, true, "purchases")
        val page = Blank()
        frame.showPage(page, null)
        assertSame(page, frame.pageView.content)
        assertSame(frame.pageView, frame.page())
        assertNull(frame.rowsList)
        val next = Blank()
        frame.showPage(next, null)
        assertSame(next, frame.pageView.content)
        assertSame(frame.pageView, frame.page())
    }

    /** What a page shows: nothing. */
    private class Blank : PageContent {
        @Composable
        override fun Content() = Unit
    }

    /** A portfolio grown long: the list takes the place of the page drawn as one Compose view, with its parts. */
    @Test fun aListTakesThePlaceOfTheComposePage() {
        frame.begin(theme, false, true, PageRoute.START)
        frame.attach(theme, true, "portfolio")
        frame.showColumn(listOf(BlankPart(ROW_DP, HEADER)), false, 0)
        val column = frame.column
        frame.showRows(3, BlankRows.of(ROW_DP), 0)
        assertNotSame("The parts left", column, frame.pageView.content)
        assertSame(frame.rowsList, frame.pageView.content)
        assertNull(frame.column)
        assertSame(frame.pageView, frame.page())
        idle()
        assertEquals("The page's parts are on top of the list", 1, UiNodes.tagged(frame.rowsList.view(), HEADER).size)
    }

    private companion object {
        const val DRAG_STEPS = 10
        const val DRAG_STEP_MS = 10L

        /** How far a finger pulls a page down: far enough to refresh the prices from its top. */
        const val PULL_DP = 300

        /** How far a page is scrolled down to be well away from its top. */
        const val FAR_DP = 1000

        /** Heights of the rows in the lists: about a coin row's, another, and rows of a long list. */
        const val ROW_DP = 40
        const val OTHER_ROW_DP = 30
        const val TALL_ROW_DP = 48
        const val FOCUS_ROW_DP = 50

        /** The system bars the window tells of: at the sides (a phone turned on its side), the top and the bottom. */
        const val SIDE_BAR_DP = 20
        const val STATUS_BAR_DP = 24
        const val NAVIGATION_BAR_DP = 48

        /** The tags of the parts on top of a list: a heading and a field, 40dp tall; tall parts to scroll past. */
        const val HEADER = "header"
        const val FIELD = "field"
        const val FIELD_DP = 40
        const val TALL_PART_DP = 600
        const val TALLER_PART_DP = 900
    }
}
