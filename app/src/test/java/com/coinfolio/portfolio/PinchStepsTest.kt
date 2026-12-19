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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Two fingers spread apart or pinched together over the chart of the real «История» page step its period: one
 * gesture steps as many periods as the fingers go far enough for, while the page is drawn anew at each step, the
 * period row shows each one chosen, a tick is felt at each, and the page keeps still. Past the shortest or the
 * longest period nothing happens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PinchStepsTest {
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
     * Two fingers on the chart's middle, side by side: put down one after the other, then moved so they are each of
     * [spans] apart in turn (in pixels), and both [DRIFT] higher each time, as a page is pulled to scroll; the page
     * settles after each move and [after] hears each span reached. Then both are lifted.
     */
    private fun pinch(vararg spans: Float, after: (Int) -> Unit = {}) {
        val middle = chart()
        val x = middle.exactCenterX()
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
            send(MotionEvent.ACTION_MOVE, spans[index], 2)
            after(index)
        }
        send(lift, spans.last(), 2)
        send(MotionEvent.ACTION_UP, spans.last(), 1)
    }

    @Test fun fingersSpreadApartStepToShorterPeriodsInOneGesture() {
        open("all")
        val scroll = scrolled()
        assertFalse("No tick before the fingers move", ticked())
        val reached = mutableListOf<String?>()
        // 1.2 times apart: no step; then 1.5 times the span of the step before, twice.
        pinch(START, START * NO_STEP, START * STEP, START * STEP * STEP) {
            reached += PERIODS.firstOrNull { label -> chosen(label) != null }
        }
        assertEquals("Всё stays, then 3г, then 1г", listOf("Всё", "3г", "1г"), reached)
        assertNotNull(chosen("1г"))
        assertTrue("A tick at each step", ticked())
        assertEquals("The page kept still", scroll, scrolled())
    }

    @Test fun fingersPinchedTogetherStepToLongerPeriods() {
        open("1m")
        pinch(START * STEP * STEP, START * STEP, START)
        assertNotNull("Two steps longer: 1м → 3м → 1г", chosen("1г"))
    }

    @Test fun pastTheLongestPeriodNothingHappens() {
        open("all")
        pinch(START * STEP, START)
        assertNotNull(chosen("Всё"))
        assertFalse("No tick when the period stays", ticked())
    }

    /**
     * The fixture has no hourly prices, so 24ч draws no chart to start from: the fingers start at 7д and spread on
     * past 24ч, where the page they step is drawn without a chart.
     */
    @Test fun pastTheShortestPeriodNothingHappens() {
        open("7d")
        val reached = mutableListOf<String?>()
        pinch(START, START * STEP, START * STEP * STEP, START * STEP * STEP * STEP) {
            reached += PERIODS.firstOrNull { label -> chosen(label) != null }
        }
        assertEquals("24ч, and 24ч stays", listOf("24ч", "24ч", "24ч"), reached)
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 50L
        const val CHART = "График стоимости"
        const val SOURCE = 0x1002 // InputDevice.SOURCE_TOUCHSCREEN

        /** The fingers' first span (px), a span that is no step yet, and one step's growth (PinchSteps: 1.4). */
        const val START = 120f
        const val NO_STEP = 1.2f
        const val STEP = 1.5f

        /** How much higher both fingers are at each move (px), as a page is pulled to scroll. */
        const val DRIFT = 40f

        /** The periods, shortest first. */
        val PERIODS = listOf("24ч", "7д", "1м", "3м", "1г", "3г", "Всё")
    }
}
