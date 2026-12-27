package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The tabs of the real «Аналитика» page under a finger: moved sideways over the page, far enough, it opens the tab
 * beside the one open (to the left the next, to the right the one before), also under a short tab's content, and
 * what the tab shows goes with the finger; a short move, a move at the first or the last tab's end, a finger over
 * the history chart (which picks its dates) and a finger moved down the page (which scrolls it) open none, and
 * what the page shows is back in its place. A swipe begun is not a scroll of the page as well, and a second finger
 * ends it. The row of the tabs stays at the page's top as the page scrolls, is tapped there, and a tab opened from
 * there is seen from its start.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnalyticsSwipeTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    /** «Аналитика» on [tab], with the fixture's fields [set] before it is drawn. */
    private fun open(tab: Int, set: Map<String, Any?> = emptyMap()) {
        screen.tab = tab
        screen.start("light", false)
        screen.open(Page.ANALYTICS, null, set, false, ::settle)
    }

    @After fun stop() = screen.stop()

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun window() = screen.fixture.activity.window.decorView

    private fun page() = screen.fixture.get("columnScroll") as ScrollState

    /** The tab open, as the page keeps it. */
    private fun tab() = ViewModelProvider(screen.fixture.activity)[AnalyticsViewModel::class.java].tab

    /** The tab of the row called [title], where it is in the window (also out of sight). */
    private fun inRow(title: String) = UiNodes.all(window(), whole = true).first { it.description == title }

    /** The tab the row marks as chosen. */
    private fun marked() = UiNodes.all(window(), whole = true).filter { it.description in TITLES && it.selected }
        .map { it.description }

    /** Where the text [said] is on the page, also out of sight. */
    private fun where(said: String): Rect = UiNodes.texts(window(), whole = true).first { it.value == said }.bounds

    /** The history chart, where it is in the window. */
    private fun chart(): Rect = UiNodes.all(window(), whole = true).first { it.description.startsWith(CHART) }.bounds

    /** One finger's event at ([x], [y]) of the window, of a touch that began at [down]. */
    private fun finger(down: Long, action: Int, x: Float, y: Float) = fingers(down, action, x to y)

    /** An event of the fingers at these places ([at], pixels of the window), of a touch that began at [down]. */
    private fun fingers(down: Long, action: Int, vararg at: Pair<Float, Float>) {
        val ids = Array(at.size) {
            MotionEvent.PointerProperties().apply {
                id = it
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val places = Array(at.size) {
            MotionEvent.PointerCoords().apply {
                x = at[it].first
                y = at[it].second
                pressure = 1f
                size = 1f
            }
        }
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(down, now, action, at.size, ids, places, 0, 0, 1f, 1f, 0, 0, SOURCE, 0)
        window().dispatchTouchEvent(event)
        event.recycle()
        settle()
    }

    /**
     * A finger put down at ([x], [y]) of the window (parts of its width and height), moved [across] of its width
     * to the right (left, if negative) and [down] of its height in [STEPS] moves, slowly; [held] runs while it is
     * still down, then it is lifted.
     */
    private fun drag(x: Float, y: Float, across: Float, down: Float = 0f, held: () -> Unit = {}) {
        val wide = window().width
        val high = window().height
        val began = SystemClock.uptimeMillis()
        finger(began, MotionEvent.ACTION_DOWN, x * wide, y * high)
        for (step in 1..STEPS) {
            val part = step.toFloat() / STEPS
            finger(began, MotionEvent.ACTION_MOVE, (x + across * part) * wide, (y + down * part) * high)
        }
        held()
        finger(began, MotionEvent.ACTION_UP, (x + across) * wide, (y + down) * high)
    }

    /** A tap at the middle of [place]. */
    private fun tap(place: Rect) {
        val began = SystemClock.uptimeMillis()
        finger(began, MotionEvent.ACTION_DOWN, place.exactCenterX(), place.exactCenterY())
        finger(began, MotionEvent.ACTION_UP, place.exactCenterX(), place.exactCenterY())
    }

    @Test fun aFingerMovedLeftOpensTheNextTabAndMovedRightTheOneBefore() {
        open(AnalyticsTabs.OVERVIEW)
        val row = inRow(OVERVIEW).bounds
        drag(RIGHT, UPPER, -FAR)
        assertEquals(AnalyticsTabs.DYNAMICS, tab())
        assertEquals(listOf(DYNAMICS), marked())
        val after = inRow(OVERVIEW).bounds
        assertEquals("The row of the tabs has not moved", row.left to row.top, after.left to after.top)
        drag(RIGHT, UPPER, -FAR)
        assertEquals(AnalyticsTabs.COMPOSITION, tab())
        drag(LEFT, UPPER, FAR)
        drag(LEFT, UPPER, FAR)
        assertEquals(AnalyticsTabs.OVERVIEW, tab())
        assertEquals(listOf(OVERVIEW), marked())
    }

    @Test fun aSwipeUnderAShortTabsContentCountsToo() {
        open(AnalyticsTabs.OVERVIEW)
        val last = UiNodes.texts(window(), whole = true).maxOf { it.bounds.bottom }
        assertTrue("The overview ends above where the finger moves: $last", last < window().height * LOWER)
        drag(RIGHT, LOWER, -FAR)
        assertEquals(AnalyticsTabs.DYNAMICS, tab())
    }

    @Test fun whatTheTabShowsGoesWithTheFingerAndAShortMoveOpensNoTab() {
        open(AnalyticsTabs.COMPOSITION)
        val title = where(ALLOCATION)
        val row = inRow(COMPOSITION).bounds
        val moved = (NEAR * window().width).toInt()
        drag(RIGHT, UPPER, -NEAR) {
            assertEquals("With the finger, to the left", title.left - moved, where(ALLOCATION).left)
            assertEquals("No higher or lower", title.top, where(ALLOCATION).top)
            assertEquals("The row of the tabs keeps still", row, inRow(COMPOSITION).bounds)
        }
        assertEquals(AnalyticsTabs.COMPOSITION, tab())
        assertEquals("What the tab shows is back where it was", title, where(ALLOCATION))
    }

    /** While the portfolio loads there is no row of tabs, and no tab to swipe to. */
    @Test fun aPageStillLoadingHasNoTabToSwipeTo() {
        open(AnalyticsTabs.OVERVIEW, mapOf("purchasesLoaded" to false))
        assertTrue("No row of tabs yet", UiNodes.all(window(), whole = true).none { it.description in TITLES })
        drag(RIGHT, UPPER, -FAR)
        assertEquals(AnalyticsTabs.OVERVIEW, tab())
    }

    @Test fun thereIsNoTabBeforeTheFirstOrAfterTheLast() {
        open(AnalyticsTabs.OVERVIEW)
        drag(LEFT, UPPER, FAR)
        assertEquals(AnalyticsTabs.OVERVIEW, tab())
        screen.stop()
        open(AnalyticsTabs.COINS)
        val title = where(CONTRIBUTION)
        drag(RIGHT, UPPER, -FAR)
        assertEquals(AnalyticsTabs.COINS, tab())
        assertEquals("What the tab shows is where it was", title, where(CONTRIBUTION))
    }

    @Test fun aFingerOverTheHistoryChartPicksItsDatesAndOpensNoTab() {
        open(AnalyticsTabs.DYNAMICS)
        val chart = chart()
        val y = chart.exactCenterY() / window().height
        assertTrue("The chart is on screen: $chart", chart.top > 0 && chart.bottom < window().height)
        drag(RIGHT, y, -FAR)
        assertEquals("The chart keeps its touch", AnalyticsTabs.DYNAMICS, tab())
        drag(LEFT, y, FAR)
        assertEquals(AnalyticsTabs.DYNAMICS, tab())
    }

    /** Once the touch is a swipe, the page under it does not take it for a scroll as well. */
    @Test fun aSwipeBegunKeepsTheFingerFromThePage() {
        open(AnalyticsTabs.COINS)
        // To the right, drifting up: far enough up to scroll the page, had the finger not gone across first.
        drag(LEFT, LOWER, FAR, -SLIGHT) {
            assertEquals("The page is not scrolled", 0, page().value)
        }
        assertEquals(AnalyticsTabs.COMPOSITION, tab())
    }

    /** A second finger makes it another gesture: what the tab shows goes back, and lifting opens nothing. */
    @Test fun aSecondFingerPutDownEndsTheSwipe() {
        open(AnalyticsTabs.COMPOSITION)
        val title = where(ALLOCATION)
        val wide = window().width
        val y = UPPER * window().height
        val began = SystemClock.uptimeMillis()
        finger(began, MotionEvent.ACTION_DOWN, RIGHT * wide, y)
        for (step in 1..STEPS) finger(began, MotionEvent.ACTION_MOVE, (RIGHT - FAR * step / STEPS) * wide, y)
        assertTrue("It went with the finger", where(ALLOCATION).left < title.left)
        val first = (RIGHT - FAR) * wide to y
        val second = RIGHT * wide to y
        val index = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        fingers(began, MotionEvent.ACTION_POINTER_DOWN or index, first, second)
        assertEquals("Back in its place", title, where(ALLOCATION))
        fingers(began, MotionEvent.ACTION_POINTER_UP or index, first, second)
        fingers(began, MotionEvent.ACTION_UP, first)
        assertEquals(AnalyticsTabs.COMPOSITION, tab())
        assertEquals(title, where(ALLOCATION))
    }

    @Test fun aFingerMovedDownThePageScrollsItAndOpensNoTab() {
        open(AnalyticsTabs.COINS)
        assertEquals(0, page().value)
        // Up the page, drifting sideways less than it goes up.
        drag(RIGHT, LOWER, -DRIFT, -FAR)
        assertTrue("The page is scrolled: ${page().value}", page().value > 0)
        assertEquals(AnalyticsTabs.COINS, tab())
    }

    @Test fun theRowOfTabsStaysInSightAndATabOpenedFromItIsSeenFromItsStart() {
        open(AnalyticsTabs.COINS)
        val heading = where(TITLE)
        val atRest = inRow(COINS).bounds
        page().dispatchRawDelta(FAR_DOWN)
        settle()
        val scrolled = page().value
        val pinned = inRow(COINS).bounds
        assertTrue("The page is scrolled past the row: $scrolled, row at ${atRest.top}", scrolled > atRest.top)
        assertEquals("The row is at the page's top, where the heading began", heading.top, where(TITLE).top + scrolled)
        assertTrue("The row is in sight: $pinned", pinned.top >= 0 && pinned.top < atRest.top)
        assertEquals("As high as it was", atRest.height(), pinned.height())
        // A finger finds it where it is drawn.
        tap(inRow(DYNAMICS).bounds)
        assertEquals(AnalyticsTabs.DYNAMICS, tab())
        assertTrue("The page went back to the row: ${page().value} of $scrolled", page().value < scrolled)
        assertEquals("The row is still at the page's top", pinned.top, inRow(DYNAMICS).bounds.top)
        val first = where(HISTORY).top
        val under = inRow(DYNAMICS).bounds.bottom
        assertTrue("The tab's first title is right under the row: $first, $under", first in under..under + NEAR_PX)
        // A tab that fits the window has nothing to scroll: the row is back where it is at rest.
        tap(inRow(COMPOSITION).bounds)
        assertEquals(AnalyticsTabs.COMPOSITION, tab())
        assertEquals(0, page().value)
        assertEquals(atRest.top, inRow(COMPOSITION).bounds.top)
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 50L
        const val SOURCE = 0x1002 // InputDevice.SOURCE_TOUCHSCREEN
        const val STEPS = 5
        const val TITLE = "Аналитика"
        const val OVERVIEW = "Обзор"
        const val DYNAMICS = "Динамика"
        const val COMPOSITION = "Состав"
        const val COINS = "Монеты"
        val TITLES = listOf(OVERVIEW, DYNAMICS, COMPOSITION, COINS)
        const val ALLOCATION = "Распределение"
        const val HISTORY = "История портфеля"

        /** A title under the row of tabs begins within this many pixels of it. */
        const val NEAR_PX = 120
        const val CONTRIBUTION = "Вклад в результат"
        const val CHART = "График стоимости"

        /** Where a finger comes down, as parts of the window: towards its right or left, upper or lower. */
        const val RIGHT = .85f
        const val LEFT = .15f
        const val UPPER = .3f
        const val LOWER = .72f

        /** How far it moves, as parts of the window: far enough for a swipe, too near for one, a drift. */
        const val FAR = .5f
        const val NEAR = .12f
        const val DRIFT = .08f

        /** A drift up or down past the touch slop only after the first move of a swipe has gone across. */
        const val SLIGHT = .03f
        const val FAR_DOWN = 100_000f
    }
}
