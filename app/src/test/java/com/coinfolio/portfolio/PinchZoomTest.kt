package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Page
import java.time.Duration
import kotlin.math.sqrt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Two fingers spread apart or pinched together over the chart of the real «История» page stretch it as far as they
 * move: the chart shows fewer days, or more, by the square of the fingers' distance, while the row of periods shows
 * none as chosen (or the one whose days they are), a tick is felt where a period is reached or passed, and the page
 * keeps still. Past the whole history nothing happens; past 7 days the fingers step to the 24 hours. The days left
 * are those around the fingers: at the right of the chart the last ones, at its left the first, and fingers moved
 * sideways slide them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PinchZoomTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    /** The portfolio's chart on the «История» page, over [horizon]. */
    private fun open(horizon: String) {
        screen.start("light", false)
        screen.open(Page.HISTORY, null, mapOf("historicalHorizon" to horizon), false, ::settle)
    }

    @After fun stop() = screen.stop()

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun window() = screen.fixture.activity.window.decorView

    /** The chart, as a screen reader meets it, where it is in the window. */
    private fun chart(): Rect = UiNodes.all(window(), whole = true).first { it.description.startsWith(CHART) }.bounds

    /** The period shown as chosen. */
    private fun chosen(label: String) = UiNodes.find(window(), "Период: $label, выбрано")

    /** Whether a tick was felt anywhere in the window. */
    private fun ticked(view: View = window()): Boolean =
        shadowOf(view).lastHapticFeedbackPerformed() == HapticFeedbackConstants.CLOCK_TICK ||
            view is ViewGroup && (0 until view.childCount).any { ticked(view.getChildAt(it)) }

    /** How far the page is scrolled. */
    private fun scrolled() = (screen.fixture.get("columnScroll") as ScrollState).value

    /**
     * Two fingers on the chart, side by side, their middle halfway along it (or where [along] says for each span:
     * that part of the chart's width from its left edge): put down one after the other, then moved so they are
     * each of [spans] apart in turn (in pixels), and both [DRIFT] higher each time, as a page is pulled to scroll;
     * the page settles after each move and [after] hears each span reached. Then both are lifted.
     */
    private fun pinch(vararg spans: Float, along: List<Float>? = null, after: (Int) -> Unit = {}) {
        val middle = chart()
        var x = middle.left + middle.width() * (along?.get(0) ?: HALFWAY)
        val y = middle.exactCenterY()
        val down = SystemClock.uptimeMillis()
        var moved = 0
        fun send(action: Int, span: Float, fingers: Int) {
            val ids = Array(fingers) {
                MotionEvent.PointerProperties().apply {
                    id = it
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val places = Array(fingers) {
                MotionEvent.PointerCoords().apply {
                    this.x = x + (if (it == 0) -span else span) / 2
                    this.y = y - moved * DRIFT
                    pressure = 1f
                    size = 1f
                }
            }
            val event = MotionEvent.obtain(
                down, SystemClock.uptimeMillis(), action, fingers, ids, places, 0, 0, 1f, 1f, 0, 0, SOURCE, 0,
            )
            window().dispatchTouchEvent(event)
            event.recycle()
            settle()
        }
        val second = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val lift = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        send(MotionEvent.ACTION_DOWN, spans[0], 1)
        send(second, spans[0], 2)
        for (index in 1 until spans.size) {
            moved = index
            x = middle.left + middle.width() * (along?.get(index) ?: HALFWAY)
            send(MotionEvent.ACTION_MOVE, spans[index], 2)
            after(index)
        }
        send(lift, spans.last(), 2)
        send(MotionEvent.ACTION_UP, spans.last(), 1)
    }

    /** The days of the whole history, and the days the chart is stretched to (0 while it shows a period). */
    private fun whole() = screen.charts().portfolioAllTime()!!.days()

    private fun days() = screen.charts().window()

    /** How many days before today the days the chart is stretched to end. */
    private fun back() = screen.charts().back()

    /** Whether the readout over the chart says the last point is now. */
    private fun now() = UiNodes.texts(window()).any { it.value.startsWith("Сейчас") }

    /** The period shown as chosen in the row; null when none is. */
    private fun period() = PERIODS.firstOrNull { label -> chosen(label) != null }

    @Test fun fingersSpreadApartLeaveFewerDaysAsFarAsTheyMove() {
        open("all")
        val whole = whole()
        val scroll = scrolled()
        assertFalse("No tick before the fingers move", ticked())
        val reached = mutableListOf<Int>()
        // 1.2 times apart, then 1.5 times that: the days go down by the square of each.
        pinch(START, START * LITTLE, START * LITTLE * MORE) {
            reached += days()
            assertNull("No period is the chosen one of a stretched chart", period())
            assertTrue("The chart is there, stretched", chart().width() > 0)
        }
        assertEquals(whole / (LITTLE * LITTLE).toDouble(), reached[0].toDouble(), 1.0)
        assertEquals(whole / (LITTLE * LITTLE * MORE * MORE).toDouble(), reached[1].toDouble(), 1.0)
        assertEquals("The days stay when the fingers lift", reached[1], days())
        assertEquals("The page kept still", scroll, scrolled())
    }

    @Test fun aPeriodPassedOnTheWayIsFelt() {
        open("all")
        assertTrue("More than three months of history", whole() > QUARTER_DAYS * 2)
        // Far enough apart to leave fewer days than three months.
        val far = sqrt(whole().toFloat() / (QUARTER_DAYS / 2))
        // At the right of the chart: the days left are the last ones, as a period's are.
        pinch(START, START * far, along = listOf(RIGHT, RIGHT))
        assertTrue(days() in 1 until QUARTER_DAYS)
        assertEquals(0, back())
        assertTrue("A tick as three months are passed", ticked())
    }

    @Test fun fingersPinchedTogetherLeaveMoreDaysUpToTheWholeHistory() {
        open("1m")
        val reached = mutableListOf<Pair<Int, String?>>()
        // Half as far apart: four times the month. Then far closer: all there is.
        pinch(START * WIDE, START * WIDE / 2, START) { reached += days() to period() }
        assertEquals(MONTH_DAYS * 4.0, reached[0].first.toDouble(), 4.0)
        assertNull(reached[0].second)
        assertEquals("The whole history is the period «Всё»", 0 to "Всё", reached[1])
        assertTrue("A tick as it is reached", ticked())
    }

    @Test fun pastTheWholeHistoryNothingHappens() {
        open("all")
        pinch(START * MORE, START)
        assertNotNull(chosen("Всё"))
        assertEquals(0, days())
        assertFalse("No tick when the chart stays", ticked())
    }

    /**
     * Fingers spread over the 7 days leave them as they are until half would be left, then step to the 24 hours.
     * The fixture has no hourly prices, so the page is drawn there without a chart, and the fingers stretch nothing
     * more.
     */
    @Test fun pastSevenDaysTheFingersStepToThe24Hours() {
        open("7d")
        val reached = mutableListOf<String?>()
        pinch(START, START * LITTLE, START * LITTLE * MORE, START * LITTLE * MORE * MORE) { reached += period() }
        assertEquals("7д stays, then 24ч, and 24ч stays", listOf("7д", "24ч", "24ч"), reached)
        assertEquals(0, days())
        assertTrue("A tick at the step", ticked())
    }

    /** Fingers spread in the middle of the chart leave the days under them: the chart ends before today. */
    @Test fun fingersSpreadInTheMiddleOfTheChartLeaveTheDaysUnderThem() {
        open("all")
        val whole = whole()
        assertTrue("The whole history ends now", now())
        pinch(START, START * MORE)
        val days = days()
        assertEquals(whole / (MORE * MORE).toDouble(), days.toDouble(), 1.0)
        // The middle of the chart is a little left of the middle of its plot, which starts after the amounts.
        val left = whole - days
        assertTrue("${back()} of $left days left out are after the chart", back() in left * 2 / 5..left * 4 / 5)
        assertNull("No period is the chosen one", period())
        assertFalse("The chart ends at the close of a day", now())
        assertFalse("No period was reached", ticked())
    }

    /** At the right of the chart the fingers keep today where it is, at its left the first day of the history. */
    @Test fun fingersAtAnEndOfTheChartKeepThatEndInPlace() {
        open("all")
        val whole = whole()
        pinch(START, START * MORE, along = listOf(RIGHT, RIGHT))
        assertEquals(whole / (MORE * MORE).toDouble(), days().toDouble(), 1.0)
        assertEquals("The last days", 0, back())
        assertTrue(now())
        pinch(START * MORE, START)
        assertNotNull("All of it again", chosen("Всё"))
        pinch(START, START * MORE, along = listOf(LEFT, LEFT))
        assertEquals(whole / (MORE * MORE).toDouble(), days().toDouble(), 1.0)
        assertEquals("The first days", whole - days(), back())
        assertFalse(now())
    }

    /**
     * Fingers moved sideways together slide the days with them: to the right, earlier days come in and no period is
     * the chosen one; back where they were, the month is shown again, felt. The page keeps still.
     */
    @Test fun fingersMovedSidewaysSlideTheDays() {
        open("1m")
        val scroll = scrolled()
        val reached = mutableListOf<Triple<Int, Int, String?>>()
        pinch(START, START, START, along = listOf(HALFWAY, HALFWAY + SLIDE, HALFWAY)) {
            reached += Triple(days(), back(), period())
            if (it == 1) assertFalse("Earlier days end at a close", now())
        }
        val (days, back, period) = reached[0]
        assertTrue("A month of days: $days", days in MONTH_DAYS..MONTH_DAYS + 1)
        // A fifth of the chart is about a quarter of its plot: 7 or 8 of the 30 days.
        assertTrue("$back days earlier", back in SLID_DAYS)
        assertNull(period)
        assertEquals("Back: the month, ending today", Triple(0, 0, "1м"), reached[1])
        assertTrue(now())
        assertTrue("A tick as the month is shown again", ticked())
        assertEquals("The page kept still", scroll, scrolled())
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 50L
        const val CHART = "График стоимости"
        const val SOURCE = 0x1002 // InputDevice.SOURCE_TOUCHSCREEN

        /** The fingers' first span (px), and how many times farther apart they go: a little, more, far. */
        const val START = 120f
        const val LITTLE = 1.2f
        const val MORE = 1.5f
        const val WIDE = 6f

        /** Days of the periods the fixture's history is stretched past: fewer than three months, about a month. */
        const val QUARTER_DAYS = 90
        const val MONTH_DAYS = 30

        /** Where along the chart's width the fingers' middle is: halfway, and well inside its last and first fifth. */
        const val HALFWAY = .5f
        const val RIGHT = .9f
        const val LEFT = .15f

        /** How far to the right the fingers slide, as a part of the chart's width, and the days that brings in. */
        const val SLIDE = .2f
        val SLID_DAYS = 5..10

        /** How much higher both fingers are at each move (px), as a page is pulled to scroll. */
        const val DRIFT = 40f

        /** The periods, shortest first. */
        val PERIODS = listOf("24ч", "7д", "1м", "3м", "1г", "3г", "Всё")
    }
}
