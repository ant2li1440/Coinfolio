package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.toSize
import com.coinfolio.portfolio.HistoryScreen.Page
import java.time.Duration
import kotlin.math.sqrt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Two fingers over the bars of «Прибыль по месяцам» on the real «Аналитика» page: spread apart they leave fewer
 * months, by the square of their distance (a tick is felt as half a year is passed), pinched together more, up
 * to all the history has, and moved sideways they slide the months; the line over the bars says which months they
 * show, the page keeps still and the history chart above stays as it was. Two fingers over the history chart
 * stretch that chart and leave the bars alone. A screen reader is offered the same as two actions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MonthsPinchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    /** «Аналитика» over the whole history, scrolled so the bars are in the middle of the window. */
    private fun open() {
        screen.start("light", false)
        screen.open(Page.ANALYTICS, null, emptyMap(), false, ::settle)
        val bars = bars()
        page().dispatchRawDelta(bars.exactCenterY() - window().height / 2f)
        settle()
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

    /** The bars: what a screen reader hears of them (which months they show) and where they are in the window. */
    private fun heard(): Pair<String, Rect> {
        var found: Pair<String, Rect>? = null
        UiNodes.walk(window(), { owner, node ->
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
            // Where it is on the page, also out of sight (its bounds are cut to what the window shows).
            val box = ComposeRect(node.positionInRoot, node.size.toSize())
            if (said?.startsWith(BARS) == true) found = said to UiNodes.onScreen(owner, box)
        }) { }
        return found!!
    }

    /** The bars, where they are in the window. */
    private fun bars(): Rect = heard().second

    /** What a screen reader offers to do with the bars, by name. */
    private fun offered(): Map<String, () -> Boolean> {
        val actions = LinkedHashMap<String, () -> Boolean>()
        UiNodes.walk(window(), { _, node ->
            val said = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
            if (said?.startsWith(BARS) == true) {
                node.config.getOrNull(SemanticsActions.CustomActions)?.forEach { actions[it.label] = it.action }
            }
        }) { }
        return actions
    }

    /** Does what a screen reader offers as [action], and lets the page show it. */
    private fun choose(action: String) {
        assertTrue("«$action» is offered: ${offered().keys}", offered().getValue(action)())
        settle()
    }

    /** The history chart, where it is in the window. */
    private fun chart(): Rect = UiNodes.all(window(), whole = true).first { it.description.startsWith(CHART) }.bounds

    /** How many months the bars show: as the line over them says («7 месяцев · …», said with the bars). */
    private fun months(): Int = SHOWN.find(heard().first)!!.groupValues[1].toInt()

    /** The line over the bars, as it is written on the page. */
    private fun line(): String = UiNodes.texts(window(), whole = true).map { it.value }.first(LINE::containsMatchIn)

    /** Whether a tick was felt anywhere in the window. */
    private fun ticked(view: View = window()): Boolean =
        shadowOf(view).lastHapticFeedbackPerformed() == HapticFeedbackConstants.CLOCK_TICK ||
            view is ViewGroup && (0 until view.childCount).any { ticked(view.getChildAt(it)) }

    /** The days the history chart is stretched to (0 while it shows a period). */
    private fun days() = screen.charts().window()

    /**
     * Two fingers side by side over [over], their middle [along] this part of its width from its left for each of
     * [spans]: put down one after the other, then moved so they are each of [spans] apart in turn (pixels); the
     * page settles after each move. Then both are lifted.
     */
    private fun pinch(over: Rect, vararg spans: Float, along: List<Float> = spans.map { HALFWAY }) {
        val y = over.exactCenterY()
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, index: Int, fingers: Int) {
            val x = over.left + over.width() * along[index]
            val ids = Array(fingers) {
                MotionEvent.PointerProperties().apply {
                    id = it
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val places = Array(fingers) {
                MotionEvent.PointerCoords().apply {
                    this.x = x + (if (it == 0) -spans[index] else spans[index]) / 2
                    this.y = y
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
        send(MotionEvent.ACTION_DOWN, 0, 1)
        send(second, 0, 2)
        for (index in 1 until spans.size) send(MotionEvent.ACTION_MOVE, index, 2)
        send(lift, spans.size - 1, 2)
        send(MotionEvent.ACTION_UP, spans.size - 1, 1)
    }

    @Test fun fingersSpreadOverTheBarsLeaveFewerMonths() {
        open()
        val whole = months()
        assertTrue("A history long enough to show a part of: $whole months", whole >= FEWEST * 2)
        val before = line()
        val scrolled = page().value
        assertFalse("No tick before the fingers move", ticked())
        // Far enough apart to leave half the months: they go down by the square of the distance.
        pinch(bars(), START, START * sqrt(2f), along = listOf(RIGHT, RIGHT))
        assertEquals(whole / 2.0, months().toDouble(), 1.0)
        assertTrue("The line over the bars says so: ${line()}", line() != before && months().toString() in line())
        assertEquals("The latest month stays: the fingers were at the right", before.substringAfterLast(" "),
            line().substringAfterLast(" "))
        assertEquals("The page kept still", scrolled, page().value)
        assertEquals("The history chart is as it was", 0, days())
        assertTrue("Half a year was passed on the way: a tick is felt", whole > HALF_YEAR && ticked())
    }

    @Test fun fingersPinchedTogetherBringEveryMonthBack() {
        open()
        val whole = months()
        val all = line()
        pinch(bars(), START, START * FAR, along = listOf(RIGHT, RIGHT))
        assertEquals("No fewer than three months are left", FEWEST, months())
        pinch(bars(), START * FAR, START)
        assertEquals(whole, months())
        assertEquals(all, line())
        pinch(bars(), START * FAR, START)
        assertEquals("Past the whole history nothing happens", all, line())
    }

    @Test fun fingersMovedSidewaysSlideTheMonths() {
        open()
        pinch(bars(), START, START * FAR, along = listOf(RIGHT, RIGHT))
        val latest = line()
        // Both fingers a third of the bars to the right, as far apart as they were: an earlier month comes in.
        pinch(bars(), START, START, along = listOf(MIDDLE_LEFT, MIDDLE_LEFT + SLIDE))
        assertEquals(FEWEST, months())
        assertTrue("Earlier months: ${line()} after $latest", line() != latest)
        pinch(bars(), START, START, along = listOf(MIDDLE_LEFT + SLIDE, MIDDLE_LEFT))
        assertEquals("And back", latest, line())
    }

    /**
     * Without two fingers: a screen reader is offered fewer months and more, a step at a time (the fewest, every
     * half a year, all), and only what there is to do.
     */
    @Test fun aScreenReaderIsOfferedFewerMonthsAndMore() {
        open()
        val whole = months()
        assertTrue("More than half a year, so there is a step between: $whole", whole > HALF_YEAR)
        assertEquals("All the months are shown: there are no more", listOf(FEWER), offered().keys.toList())
        choose(FEWER)
        assertEquals(HALF_YEAR, months())
        assertEquals(listOf(MORE, FEWER), offered().keys.toList())
        choose(FEWER)
        assertEquals(FEWEST, months())
        assertEquals("No fewer than three", listOf(MORE), offered().keys.toList())
        choose(MORE)
        choose(MORE)
        assertEquals(whole, months())
    }

    @Test fun fingersOverTheHistoryChartLeaveTheBarsAlone() {
        open()
        val all = line()
        // Up to the chart, in the middle of the window too: clear of the tabs under the page.
        page().dispatchRawDelta(chart().exactCenterY() - window().height / 2f)
        settle()
        pinch(chart(), START, START * sqrt(2f))
        assertTrue("The chart is stretched to fewer days: ${days()}", days() > 0)
        assertEquals("The bars show the months they did", all, line())
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 50L
        const val BARS = "Столбцы по месяцам"
        const val CHART = "График стоимости"
        const val MORE = "Показать больше месяцев"
        const val FEWER = "Показать меньше месяцев"
        const val HALF_YEAR = 6
        const val SOURCE = 0x1002 // InputDevice.SOURCE_TOUCHSCREEN

        /** How the bars are said: «Столбцы по месяцам: 7 месяцев · …». */
        val SHOWN = Regex("$BARS: (\\d+) ")

        /** What only the line over the bars has: after how long the months are together, the first of them. */
        val LINE = Regex(" · \\S+ 20\\d\\d")

        /** The fewest months the bars show. */
        const val FEWEST = 3

        /** The fingers' first span (px), and how many times farther apart they go to leave the fewest months. */
        const val START = 120f
        const val FAR = 4f

        /** Where along the bars the fingers' middle is: halfway, at the right end, and left of the middle. */
        const val HALFWAY = .5f
        const val RIGHT = .9f
        const val MIDDLE_LEFT = .35f

        /** How far the fingers slide, as a part of the bars' width: a month of three. */
        const val SLIDE = .34f
    }
}
