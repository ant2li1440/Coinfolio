package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Companion.COIN
import com.coinfolio.portfolio.HistoryScreen.Page
import java.time.Duration
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/**
 * How the history chart comes on screen, frame by frame, in the real MainActivity (HistoryScreen's). A chart with
 * new content (another period, another chart type) is first drawn faint, 28 % opaque, with only its axes and dates;
 * then it becomes opaque within about 290 ms while its line is drawn in from the left within about 350 ms, and the
 * chosen date's mark comes last. The same chart shown again after a screen without it only fades in; the same chart
 * drawn again (a new price, a page drawn again in the middle of the motion) is shown at once; a touch makes a fading
 * chart opaque at once; a chart beyond the screen's edge is not faded in, only drawn in; with motion off nothing
 * moves. The old chart is never drawn over the new one.
 *
 * What is measured is what the screen shows, so the motion can be drawn another way (by Compose) and shown to stay
 * the same: how opaque the chart is, from its dates, which are drawn from the first frame; and how far from the left
 * it is drawn, as the first column that differs from the chart at rest seen as opaque as that.
 *
 * Robolectric's choreographer is paused while the chart moves, as a device's is between frames: a frame comes only
 * when the clock is moved on, so the first frame of a motion can be drawn before the motion moves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi") // a phone: a coin's chart is beyond the screen's edge
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the motion can be seen
class HistoryChartMotionTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    /** How opaque the chart is and how far from the left it is drawn, at one moment. */
    private data class Seen(val opacity: Double, val reach: Double)

    /** The chart at the moments of [MOMENTS]: its first frame, the middle of its motion, late in it, at rest. */
    private class Motion(seen: List<Seen>) {
        val start = seen[0]
        val middle = seen[1]
        val late = seen[2]
        val end = seen[3]
    }

    /** The portfolio's chart of a year on the «История» page, at rest. */
    @Before fun start() {
        screen.start("light", false)
        screen.open(Page.HISTORY, null, mapOf("historicalHorizon" to "1y"), false, ::settle)
    }

    /**
     * First the choreographer runs again and a frame comes: a frame asked for while it was paused holds back what is
     * queued after it (see RowMotionTest).
     */
    @After fun stop() {
        ShadowChoreographer.setPaused(false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        screen.stop()
    }

    /** Runs what is due, with the clock moved on so the page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** From now on a frame comes only when the clock is moved on. */
    private fun pause() = ShadowChoreographer.setPaused(true)

    /**
     * Runs what is queued and one frame, as a device does: Compose recomposes, then the window is laid out and
     * drawn. Motion that starts in this frame has not moved yet.
     */
    private fun frame() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
    }

    /**
     * Runs frame after frame for [millis]: Compose's clock, which draws the line in, and the main looper's go on
     * together. Compose is not waited for: with the choreographer paused, a frame it waits for would never come.
     */
    private fun after(millis: Long) {
        repeat((millis / FRAME_MS).toInt()) {
            compose.mainClock.advanceTimeBy(FRAME_MS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        }
    }

    private fun window() = screen.fixture.activity.window.decorView

    /**
     * The chart, as a screen reader meets it: its description says what it shows («График стоимости…»). Its bounds
     * are all of it, also what is out of sight.
     */
    private fun chartNode() = UiNodes.all(window(), whole = true).first { it.description.startsWith(CHART) }

    /**
     * The chart as the screen shows it now. The window is drawn twice and the second picture kept: Compose views
     * bring what they show up to date when they are drawn, and Robolectric draws nothing by itself.
     */
    private fun chart(): Bitmap {
        val root = window()
        fun picture() = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            .also { root.draw(Canvas(it)) }
        picture()
        val drawn = picture()
        val at = chartNode().bounds
        return Bitmap.createBitmap(drawn, at.left, at.top, at.width(), at.height())
    }

    /** The chart once its motion has ended; then the choreographer runs again. */
    private fun atRest(): Bitmap {
        after(REST_MS)
        val rest = chart()
        ShadowChoreographer.setPaused(false)
        settle()
        return rest
    }

    private fun px(dp: Int) = (dp * screen.fixture.activity.resources.displayMetrics.density).toInt()

    /** The rows of the dates under the plot: drawn from the first frame, nothing of the line reaches them. */
    private fun dateRows(full: Bitmap) = full.height - px(DATES_DP) until full.height

    /** The chart's background: the most frequent colour of [full]'s dates rows. */
    private fun background(full: Bitmap): Int {
        val counts = HashMap<Int, Int>()
        for (y in dateRows(full)) for (x in 0 until full.width) counts.merge(full.getPixel(x, y), 1, Int::plus)
        return counts.maxBy { it.value }.key
    }

    /**
     * How opaque [now] shows the chart at rest ([full]): over the dates, the share of each colour's way from the
     * background to the chart at rest (least squares), 0 for none of it, 1 for all.
     */
    private fun opacity(now: Bitmap, full: Bitmap): Double {
        val bg = background(full)
        var drawn = 0.0
        var whole = 0.0
        for (y in dateRows(full)) for (x in 0 until full.width) {
            val rest = full.getPixel(x, y)
            val shown = now.getPixel(x, y)
            for (c in CHANNELS) {
                val way = (c(rest) - c(bg)).toDouble()
                drawn += (c(shown) - c(bg)) * way
                whole += way * way
            }
        }
        return drawn / whole
    }

    /**
     * How far from the left [now] shows the chart at rest ([full]), as a share of its width: the first column above
     * the dates with more than a few pixels that differ from the chart at rest seen as opaque as [now]; 1 when none
     * does. The few pixels let the line's first edge be smoothed a little differently while the line is cut.
     */
    private fun reach(now: Bitmap, full: Bitmap): Double {
        val bg = background(full)
        val a = opacity(now, full)
        val column = (0 until full.width).firstOrNull { x ->
            (0 until dateRows(full).first).count { y ->
                val rest = full.getPixel(x, y)
                val shown = now.getPixel(x, y)
                CHANNELS.any { c -> abs(c(shown) - (c(bg) + a * (c(rest) - c(bg)))) > TOLERANCE }
            } > MISSING
        }
        return if (column == null) 1.0 else column.toDouble() / full.width
    }

    /** Taps [description] on the page («Период: 1м»), as a finger does. */
    private fun tap(description: String) = assertTrue(description, UiNodes.find(window(), description)!!.click())

    /** Draws the page again, as a new price or a chosen date does. */
    private fun drawAgain() = screen.fixture.invoke("render")

    /** A finger is put on the chart's middle and taken away. */
    private fun touchChart() {
        val place = chartNode().bounds
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL)) {
            val event = MotionEvent.obtain(time, time, action, place.exactCenterX(), place.exactCenterY(), 0)
            window().dispatchTouchEvent(event)
            event.recycle()
        }
    }

    /**
     * The chart after [change], at the moments of [MOMENTS] from the frame it is first drawn in, then at rest:
     * how opaque it is and how far it is drawn at each.
     */
    private fun moving(change: () -> Unit): Motion {
        pause()
        change()
        frame()
        val shown = mutableListOf(chart())
        var at = 0L
        for (moment in MOMENTS.drop(1)) {
            after(moment - at)
            at = moment
            shown += chart()
        }
        val rest = atRest()
        return Motion(shown.map { Seen(opacity(it, rest), reach(it, rest)) })
    }

    /** A chart with new content: faint and only its axes, then opaque and drawn in, its date's mark last. */
    private fun assertNewChartMoves(change: () -> Unit) {
        val motion = moving(change)
        assertEquals("Faint at first", START_OPACITY, motion.start.opacity, OPACITY_SLACK)
        assertTrue("Only the axes and dates at first: ${motion.start.reach}", motion.start.reach < AXES)
        assertTrue("Fading in: ${motion.middle.opacity}", motion.middle.opacity in MIDDLE_OPACITY)
        assertTrue("Drawn in from the left: ${motion.middle.reach}", motion.middle.reach in MIDDLE_REACH)
        assertEquals("Opaque by then", 1.0, motion.late.opacity, OPACITY_SLACK)
        assertTrue("The line is drawn in after the chart is opaque: ${motion.late.reach}", motion.late.reach < 1.0)
        assertEquals("Then at rest", AT_REST, motion.end)
    }

    @Test fun aChartOfAnotherPeriodFadesInWhileItsLineIsDrawnInFromTheLeft() =
        assertNewChartMoves { tap("Период: 1м") }

    @Test fun aChartOfAnotherTypeMovesTheSameWay() = assertNewChartMoves { tap("График: Прибыль") }

    @Test fun theSameChartShownAgainAfterAScreenWithoutItOnlyFadesIn() {
        screen.fixture.set("balancesHidden", true)
        drawAgain()
        settle()
        val motion = moving {
            screen.fixture.set("balancesHidden", false)
            drawAgain()
        }
        assertEquals("Faint at first", START_OPACITY, motion.start.opacity, OPACITY_SLACK)
        assertEquals("Its line whole from the first frame", 1.0, motion.start.reach, 0.0)
        assertTrue("Fading in: ${motion.middle.opacity}", motion.middle.opacity in MIDDLE_OPACITY)
        assertEquals("At rest once opaque", AT_REST, motion.late)
        assertEquals(AT_REST, motion.end)
    }

    @Test fun theSameChartDrawnAgainIsShownAtOnce() {
        assertEquals("As it is at rest", AT_REST, moving { drawAgain() }.start)
    }

    @Test fun aPageDrawnAgainInTheMiddleOfTheMotionShowsTheChartAtRest() {
        pause()
        tap("Период: 1м")
        frame()
        after(MOVED_MS)
        drawAgain()
        frame()
        val shown = chart()
        val rest = atRest()
        assertEquals("Opaque", 1.0, opacity(shown, rest), OPACITY_SLACK)
        assertEquals("Drawn in full, its date's mark too", 1.0, reach(shown, rest), 0.0)
    }

    @Test fun aTouchMakesAFadingChartOpaqueAtOnceWhileItsLineIsStillDrawnIn() {
        pause()
        tap("Период: 1м")
        frame()
        after(MOVED_MS)
        touchChart()
        frame()
        val touched = chart()
        val rest = atRest()
        assertEquals("Opaque", 1.0, opacity(touched, rest), OPACITY_SLACK)
        assertTrue("Still drawn in: ${reach(touched, rest)}", reach(touched, rest) < TOUCHED_REACH)
    }

    /** Motion turned off while a chart fades in (in the settings, or by the system) leaves it opaque at once. */
    @Test fun motionTurnedOffWhileAChartFadesInLeavesItOpaqueAtOnce() {
        pause()
        tap("Период: 1м")
        frame()
        after(MOVED_MS)
        (screen.fixture.get("motion") as AuroraMotion).setEnabled(false)
        frame()
        val off = chart()
        assertEquals("Opaque", 1.0, opacity(off, atRest()), OPACITY_SLACK)
    }

    @Test fun withMotionOffANewChartIsShownAtOnce() {
        (screen.fixture.get("motion") as AuroraMotion).setEnabled(false)
        assertEquals("As it is at rest", AT_REST, moving { tap("Период: 1м") }.start)
    }

    /**
     * On a phone a coin's chart is below the screen's edge: a chart of another type drawn there is not faded in,
     * so when it is scrolled to it is opaque at once, with its line still being drawn in.
     */
    @Test fun aChartBeyondTheScreensEdgeIsNotFadedIn() {
        screen.open(Page.COIN, COIN, mapOf("historicalHorizon" to "1y"), false, ::settle)
        assertTrue("Below the screen's edge", chartNode().bounds.top >= window().height)
        pause()
        screen.fixture.set("coinChart", ChartType.VALUE)
        drawAgain()
        frame()
        // The page is scrolled at once to the chart's top, as a page drawn as one Compose view scrolls.
        val page = screen.fixture.get("pageView") as View
        val pageTop = IntArray(2).also { page.getLocationOnScreen(it) }[1]
        val scroll = screen.fixture.get("columnScroll") as ScrollState
        scroll.dispatchRawDelta((chartNode().bounds.top - pageTop).toFloat())
        frame()
        val shown = chart()
        val rest = atRest()
        assertEquals("Opaque", 1.0, opacity(shown, rest), OPACITY_SLACK)
        assertTrue("Being drawn in: ${reach(shown, rest)}", reach(shown, rest) < SCROLLED_REACH)
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val FRAME_MS = 16L

        /** Long after every motion has ended. */
        const val REST_MS = 1000L

        const val CHART = "График "

        /** The dates under the plot, from the chart's foot. */
        const val DATES_DP = 12

        /** How far a colour may stray from the chart at rest seen as opaque; how many such pixels a column may have. */
        const val TOLERANCE = 12
        const val MISSING = 5

        /**
         * When the chart is looked at, from the frame it is first drawn in: then, in the middle of its motion, when
         * it is opaque but its line is not yet whole, and at rest.
         */
        val MOMENTS = listOf(0L, 96L, 320L, 400L)

        /** How faint the chart is drawn at first; how opaque and how far drawn in the middle (one frame either way). */
        /** Opaque and drawn in full, its date's mark too. */
        val AT_REST = Seen(1.0, 1.0)

        const val START_OPACITY = 0.28
        const val OPACITY_SLACK = 0.01
        val MIDDLE_OPACITY = 0.6..0.88
        val MIDDLE_REACH = 0.45..0.72

        /** The plot begins a tenth of the chart's width from its left: what lies left of this are the axes. */
        const val AXES = 0.12

        /** The motion has moved, two frames in. */
        const val MOVED_MS = 32L
        const val TOUCHED_REACH = 0.9
        const val SCROLLED_REACH = 0.3

        val CHANNELS = listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)
    }
}
