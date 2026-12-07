package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The history chart (PerformanceChartView) as the screen, a finger, a keyboard and a screen reader
 * meet it: every chart type in both themes and both languages is drawn exactly as recorded in
 * charts/charts.png, a new chart draws itself in once, the first date shown is the latest one or the
 * chosen one, a sideways drag or a tap picks the date under the finger, the arrow keys step through
 * the dates, a screen reader hears what the chart shows, and a chart taken off the screen can still
 * be drawn while it fades out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PerformanceChartTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val light = AuroraTheme.palette(activity)
    private val picked = mutableListOf<Pair<PerformanceSeries.Point?, PerformanceSeries.Bar?>>()
    private val listener = PerformanceChartView.Listener { point, bar -> picked += point to bar }
    private val frame = history()

    @Before fun russian() = I18n.use(false)

    /** Lets Compose finish what the test started, then closes the activity (see InsightsScreenTest). */
    @After fun close() {
        I18n.use(false)
        settle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        settle()
    }

    /** Lets [millis] pass on the clock, so animations run their course. */
    private fun after(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        settle()
    }

    private fun chart(
        type: PerformanceChartView.Type,
        palette: AuroraTheme.Palette = light,
        selectedAt: Long = 0,
    ) = PerformanceChartView(activity, frame, type, palette, selectedAt, listener)

    /** [chart] alone on screen, CELL_WIDTH by CELL_HEIGHT pixels, in a frame that records whether it may scroll. */
    private fun shown(chart: View): Parent {
        val parent = Parent()
        parent.addView(chart, FrameLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT))
        activity.setContentView(
            FrameLayout(activity).apply { addView(parent, FrameLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT)) },
        )
        idle()
        return parent
    }

    /** A page around the chart that notes when the chart asks it not to scroll. */
    private inner class Parent : FrameLayout(activity) {
        var keptFromScrolling = false

        override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
            if (disallow) keptFromScrolling = true
            super.requestDisallowInterceptTouchEvent(disallow)
        }
    }

    /**
     * What [view] shows once the screen has drawn it: Robolectric does not draw on its own, so the
     * screen's first frame is drawn here first (the old chart drew its grid differently only then).
     */
    private fun drawn(view: View): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            view.draw(canvas)
            bitmap.eraseColor(0)
            view.draw(canvas)
        }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun touch(view: View, action: Int, x: Float, y: Float = CELL_HEIGHT / 2f) {
        val at = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(at, at, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
        settle()
    }

    private fun press(view: View, code: Int) {
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        settle()
    }

    /**
     * Lets Compose catch up with what the test changed. On a phone Compose hears of changed state on
     * its next frame; under Robolectric an earlier test can leave that frame unanswered for the rest
     * of the run (its posted callback is dropped between tests), so the changes are sent here.
     */
    private fun settle() {
        Snapshot.sendApplyNotifications()
        compose.waitForIdle()
    }

    private fun lastPoint() = picked.last().first

    @Test fun everyChartIsDrawnAsRecorded() {
        val rows = listOf(light to false, AuroraTheme.dark() to false, light to true)
        val drawn = Bitmap.createBitmap(CELL_WIDTH * TYPES.size, CELL_HEIGHT * rows.size, Bitmap.Config.ARGB_8888)
        // Each row is built, shown and drawn in its own language, as a page is.
        for ((index, row) in rows.withIndex()) {
            val (palette, english) = row
            I18n.use(english)
            val cells = LinearLayout(activity)
            for (type in TYPES) {
                val cell = FrameLayout(activity).apply { setBackgroundColor(palette.background) }
                cell.addView(chart(type, palette), FrameLayout.LayoutParams(-1, -1))
                cells.addView(cell, LinearLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT))
            }
            activity.setContentView(
                FrameLayout(activity).apply {
                    addView(cells, FrameLayout.LayoutParams(CELL_WIDTH * TYPES.size, CELL_HEIGHT))
                },
            )
            idle()
            after(SETTLED_MS)
            assertEquals("The whole row is laid out, wider than the screen", drawn.width, cells.width)
            Canvas(drawn).drawBitmap(drawn(cells), 0f, index * CELL_HEIGHT.toFloat(), null)
        }
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "charts.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy charts.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        DrawnPictures.keepIfDifferent("PerformanceChartTest", recorded, drawn)
        assertEquals(recorded.width, drawn.width)
        assertEquals(recorded.height, drawn.height)
        val expected = pixels(recorded)
        val actual = pixels(drawn)
        val wrong = mutableListOf<String>()
        for (r in rows.indices) for (t in TYPES.indices) {
            val differs = (r * CELL_HEIGHT until (r + 1) * CELL_HEIGHT).any { y ->
                (t * CELL_WIDTH until (t + 1) * CELL_WIDTH).any { x ->
                    expected[y * drawn.width + x] != actual[y * drawn.width + x]
                }
            }
            if (differs) wrong += "${ROW_NAMES[r]} ${TYPES[t]}"
        }
        assertEquals("Charts drawn differently", emptyList<String>(), wrong)
    }

    @Test fun aNewChartDrawsItselfInOnceFromTheLeft() {
        val still = chart(PerformanceChartView.Type.VALUE)
        shown(still)
        val settled = pixels(drawn(still))
        val fresh = chart(PerformanceChartView.Type.VALUE)
        shown(fresh)
        fresh.animateIn(DRAW_IN_MS)
        // Only the axes and dates at first: no line yet beyond the axis labels.
        assertEquals("No line at the start", 0, linePixels(pixels(drawn(fresh))))
        assertTrue("The settled chart has its line", linePixels(settled) > MIN_LINE)
        after(SETTLED_MS)
        assertTrue("Then it is drawn in full", settled.contentEquals(pixels(drawn(fresh))))
    }

    /** Pixels of the chart line's colour right of the axis labels. */
    private fun linePixels(pixels: IntArray) =
        pixels.indices.count { it % CELL_WIDTH > CELL_WIDTH / 4 && pixels[it] == light.chartLine }

    @Test fun aChartIsNotDrawnUntilItIsOnScreen() {
        val chart = chart(PerformanceChartView.Type.VALUE)
        assertFalse(chart.hasDrawn())
        shown(chart)
        drawn(chart)
        assertTrue(chart.hasDrawn())
    }

    @Test fun theFirstDateIsTheLatestValuedOneOrTheChosenOne() {
        chart(PerformanceChartView.Type.VALUE)
        // The last point has no valuation: the latest valued one is shown.
        assertSame(frame.points[LAST_VALUED], lastPoint())
        assertNull(picked.last().second)
        chart(PerformanceChartView.Type.PRICE, selectedAt = frame.points[CHOSEN].at + HOUR_MS)
        assertSame(frame.points[CHOSEN], lastPoint())
        val bars = chart(PerformanceChartView.Type.BARS)
        val bar = picked.last().second
        assertNotNull("Bars show the latest period", bar)
        assertEquals(frame.bars().last().at, bar!!.at)
        assertSame("With the last valuation in it", frame.points[LAST_VALUED], lastPoint())
        assertNull("Bars have no chosen date", bars.selectedPoint())
        val line = chart(PerformanceChartView.Type.PROFIT, selectedAt = frame.points[CHOSEN].at)
        assertSame(frame.points[CHOSEN], line.selectedPoint())
    }

    @Test fun aSidewaysDragPicksTheDateUnderTheFingerAndKeepsThePageStill() {
        val chart = chart(PerformanceChartView.Type.VALUE)
        var clicks = 0
        chart.setOnClickListener { clicks++ }
        val page = shown(chart)
        val latest = lastPoint()!!
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .8f)
        touch(chart, MotionEvent.ACTION_MOVE, CELL_WIDTH * .6f)
        assertTrue("The page does not scroll while the finger picks dates", page.keptFromScrolling)
        val during = lastPoint()!!
        assertTrue("An earlier date while dragging left", during.at < latest.at)
        touch(chart, MotionEvent.ACTION_MOVE, CELL_WIDTH * .4f)
        touch(chart, MotionEvent.ACTION_UP, CELL_WIDTH * .4f)
        val end = lastPoint()!!
        assertTrue("Further left, earlier still", end.at < during.at)
        assertEquals("The chart is clicked once, when the finger lifts", 1, clicks)
        assertSame(end, chart.selectedPoint())
        // A tap at the same place picks the same date.
        val tapped = chart(PerformanceChartView.Type.VALUE)
        shown(tapped)
        touch(tapped, MotionEvent.ACTION_DOWN, CELL_WIDTH * .4f)
        touch(tapped, MotionEvent.ACTION_UP, CELL_WIDTH * .4f)
        assertSame(end, lastPoint())
    }

    @Test fun anUpwardSwipeIsLeftToThePage() {
        val chart = chart(PerformanceChartView.Type.VALUE)
        val page = shown(chart)
        val before = picked.size
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .8f, CELL_HEIGHT * .8f)
        touch(chart, MotionEvent.ACTION_MOVE, CELL_WIDTH * .78f, CELL_HEIGHT * .2f)
        assertFalse("The page may scroll", page.keptFromScrolling)
        assertEquals("No date picked while the page scrolls", before, picked.size)
    }

    @Test fun aTouchThePageTakesOverPicksNothing() {
        val chart = chart(PerformanceChartView.Type.VALUE)
        var clicks = 0
        chart.setOnClickListener { clicks++ }
        shown(chart)
        val before = picked.size
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .3f)
        // The page starts scrolling and takes the finger from the chart.
        touch(chart, MotionEvent.ACTION_CANCEL, CELL_WIDTH * .3f)
        assertEquals("No date picked", before, picked.size)
        assertEquals("The chart is not clicked", 0, clicks)
    }

    @Test fun aTouchListenerSeesTheFingerGoDownAndTheChartStillAnswers() {
        val chart = chart(PerformanceChartView.Type.PROFIT)
        val seen = mutableListOf<Int>()
        chart.setOnTouchListener { _, event ->
            seen += event.actionMasked
            false
        }
        shown(chart)
        val latest = lastPoint()!!
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .3f)
        touch(chart, MotionEvent.ACTION_UP, CELL_WIDTH * .3f)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), seen)
        assertTrue(lastPoint()!!.at < latest.at)
    }

    @Test fun theArrowKeysStepThroughTheDates() {
        val chart = chart(PerformanceChartView.Type.VALUE, selectedAt = frame.points[1].at)
        shown(chart)
        // A keyboard takes the screen out of touch mode.
        assertTrue(chart.requestFocusFromTouch())
        press(chart, KeyEvent.KEYCODE_DPAD_LEFT)
        assertSame(frame.points[0], lastPoint())
        press(chart, KeyEvent.KEYCODE_DPAD_LEFT)
        assertSame("The first date is the first", frame.points[0], lastPoint())
        press(chart, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(chart, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertSame(frame.points[2], lastPoint())
        val bars = chart(PerformanceChartView.Type.BARS)
        shown(bars)
        assertTrue(bars.requestFocusFromTouch())
        press(bars, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(frame.bars()[frame.bars().size - 2].at, picked.last().second!!.at)
    }

    @Test fun aScreenReaderHearsWhatTheChartShowsAndHowToUseIt() {
        val descriptions = TYPES.map { type -> UiNodes.all(shown(chart(type))).map { it.description } }
        assertEquals(
            listOf(
                "График стоимости и вложенной суммы",
                "График прибыли и убытка в долларах",
                "График доходности в процентах",
                "Прибыль по периодам",
                "График цены монеты с ценой безубыточности и покупками",
            ).map { listOf("$it. Коснитесь графика или используйте стрелки, чтобы выбрать дату.") },
            descriptions,
        )
        I18n.use(true)
        val english = UiNodes.all(shown(chart(PerformanceChartView.Type.VALUE))).single().description
        assertFalse("In English: $english", english.any { it in 'а'..'я' })
        var clicks = 0
        val chart = chart(PerformanceChartView.Type.PRICE)
        chart.setOnClickListener { clicks++ }
        assertTrue(UiNodes.all(shown(chart)).single().click())
        assertEquals(1, clicks)
    }

    @Test fun aChartTakenOffTheScreenIsStillDrawnWhileItFadesOut() {
        val chart = chart(PerformanceChartView.Type.PRICE)
        val page = shown(chart)
        val onScreen = pixels(drawn(chart))
        // As AuroraMotion does: the old chart leaves the page and is drawn in its overlay.
        page.removeView(chart)
        idle()
        chart.layout(0, 0, CELL_WIDTH, CELL_HEIGHT)
        page.overlay.add(chart)
        // Nothing lays out an overlay's views, so the test does not wait for Compose to settle there.
        shadowOf(Looper.getMainLooper()).idle()
        val overlay = pixels(drawn(page))
        page.overlay.remove(chart)
        val wrong = onScreen.indices.count { onScreen[it] != overlay[it] }
        assertEquals("Pixels drawn differently in the overlay", 0, wrong)
    }

    private companion object {
        const val RECORDED = "charts/charts.png"
        const val CELL_WIDTH = 540
        const val CELL_HEIGHT = 330
        const val SETTLED_MS = 1000L
        const val DRAW_IN_MS = 350L
        const val MIN_LINE = 50
        const val DAY_MS = 86_400_000L
        const val HOUR_MS = 3_600_000L
        const val DAYS = 60

        /** No valuation from GAP_FROM to GAP_TO and on the last day. */
        const val GAP_FROM = 20
        const val GAP_TO = 24
        const val LAST_VALUED = DAYS - 2
        const val CHOSEN = 10
        const val SECOND_BUY = 30
        val TYPES = PerformanceChartView.Type.values().toList()
        val ROW_NAMES = listOf("light", "dark", "english")

        /**
         * Sixty days of a portfolio of one coin bought twice: the profit swings above and below
         * zero, and five days in the middle and the last day have no valuation.
         */
        fun history(): PerformanceSeries.Frame {
            val first = LocalDate.parse("2025-01-01").toEpochDay() * DAY_MS
            val points = (0 until DAYS).map { day ->
                val invested = if (day < SECOND_BUY) 1000.0 else 1500.0
                val quantity = if (day < SECOND_BUY) 10.0 else 15.0
                val valued = day !in GAP_FROM..GAP_TO && day != DAYS - 1
                val profit = (abs(day % 20 - 10) - 5) * 30.0
                val value = invested + profit
                PerformanceSeries.Point(
                    first + (day + 1) * DAY_MS, if (valued) value else null, invested, invested, 0.0,
                    value / invested, if (valued) value / quantity else null, invested / quantity, quantity,
                    invested, emptyList(), emptyList(), false,
                )
            }
            val buys = listOf(
                Portfolio.Purchase("a", "bitcoin", 10.0, 100.0, "2025-01-03"),
                Portfolio.Purchase("b", "bitcoin", 5.0, 100.0, "2025-01-31"),
            ).map { PerformanceSeries.Trade(it) }
            return PerformanceSeries.Frame(points, buys, first, first + DAYS * DAY_MS, false)
        }
    }
}
