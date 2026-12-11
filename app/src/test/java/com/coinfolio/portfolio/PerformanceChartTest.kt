package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * The history chart (HistoryChart, alone in a view as [LoneChart]) as the screen, a finger, a keyboard
 * and a screen reader meet it: every chart type in both themes and both languages is drawn exactly as recorded in
 * charts/charts.png, a new chart draws itself in once, the first date shown is the latest one or the
 * chosen one, a sideways drag or a tap picks the date under the finger, the arrow keys step through
 * the dates, a chart focused from a keyboard is drawn under the focus highlight, a screen reader
 * hears what the chart shows, and a chart taken off the screen can still be drawn while it fades out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PerformanceChartTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val light = AuroraTheme.palette(activity)
    private val picked = mutableListOf<PerformanceSeries.Point>()
    private val listener = ChartState.Listener { point -> picked += point }
    private val frame = history()

    @Before fun russian() = AppLanguage.use(false)

    /** Lets Compose finish what the test started, then closes the activity (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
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
        type: ChartType,
        palette: AuroraTheme.Palette = light,
        selectedAt: Long = 0,
    ) = LoneChart(activity, frame, type, palette, selectedAt, listener)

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
        compose.waitForIdleIfShown()
    }

    private fun lastPoint() = picked.last()

    @Test fun everyChartIsDrawnAsRecorded() {
        val rows = listOf(light to false, AuroraTheme.dark() to false, light to true)
        val drawn = Bitmap.createBitmap(CELL_WIDTH * TYPES.size, CELL_HEIGHT * rows.size, Bitmap.Config.ARGB_8888)
        // Each row is built, shown and drawn in its own language, as a page is.
        for ((index, row) in rows.withIndex()) {
            val (palette, english) = row
            AppLanguage.use(english)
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
        val still = chart(ChartType.VALUE)
        shown(still)
        val settled = pixels(drawn(still))
        val fresh = chart(ChartType.VALUE)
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

    @Test fun theFirstDateIsTheLatestValuedOneOrTheChosenOne() {
        chart(ChartType.VALUE)
        // The last point has no valuation: the latest valued one is shown.
        assertSame(frame.points[LAST_VALUED], lastPoint())
        chart(ChartType.PRICE, selectedAt = frame.points[CHOSEN].at + HOUR_MS)
        assertSame(frame.points[CHOSEN], lastPoint())
        val line = chart(ChartType.PROFIT, selectedAt = frame.points[CHOSEN].at)
        assertSame(frame.points[CHOSEN], line.selectedPoint())
    }

    @Test fun aSidewaysDragPicksTheDateUnderTheFingerAndKeepsThePageStill() {
        val chart = chart(ChartType.VALUE)
        var clicks = 0
        chart.setOnClickListener { clicks++ }
        val page = shown(chart)
        val latest = lastPoint()
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .8f)
        touch(chart, MotionEvent.ACTION_MOVE, CELL_WIDTH * .6f)
        assertTrue("The page does not scroll while the finger picks dates", page.keptFromScrolling)
        val during = lastPoint()
        assertTrue("An earlier date while dragging left", during.at < latest.at)
        touch(chart, MotionEvent.ACTION_MOVE, CELL_WIDTH * .4f)
        touch(chart, MotionEvent.ACTION_UP, CELL_WIDTH * .4f)
        val end = lastPoint()
        assertTrue("Further left, earlier still", end.at < during.at)
        assertEquals("The chart is clicked once, when the finger lifts", 1, clicks)
        assertSame(end, chart.selectedPoint())
        // A tap at the same place picks the same date.
        val tapped = chart(ChartType.VALUE)
        shown(tapped)
        touch(tapped, MotionEvent.ACTION_DOWN, CELL_WIDTH * .4f)
        touch(tapped, MotionEvent.ACTION_UP, CELL_WIDTH * .4f)
        assertSame(end, lastPoint())
    }

    @Test fun anUpwardSwipeIsLeftToThePage() {
        val chart = chart(ChartType.VALUE)
        val page = shown(chart)
        val before = picked.size
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .8f, CELL_HEIGHT * .8f)
        touch(chart, MotionEvent.ACTION_MOVE, CELL_WIDTH * .78f, CELL_HEIGHT * .2f)
        assertFalse("The page may scroll", page.keptFromScrolling)
        assertEquals("No date picked while the page scrolls", before, picked.size)
    }

    @Test fun aTouchThePageTakesOverPicksNothing() {
        val chart = chart(ChartType.VALUE)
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

    @Test fun theFingerGoingDownIsToldOnceAndTheChartStillAnswers() {
        val chart = chart(ChartType.PROFIT)
        var told = 0
        chart.onFingerDown { told++ }
        shown(chart)
        val latest = lastPoint()
        touch(chart, MotionEvent.ACTION_DOWN, CELL_WIDTH * .3f)
        assertEquals(1, told)
        touch(chart, MotionEvent.ACTION_UP, CELL_WIDTH * .3f)
        assertEquals(1, told)
        assertTrue(lastPoint().at < latest.at)
    }

    @Test fun theArrowKeysStepThroughTheDates() {
        val chart = chart(ChartType.VALUE, selectedAt = frame.points[1].at)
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
    }

    /** A finger on the screen: the window goes into touch mode, as it does on a touch. */
    private fun touchMode(view: View) {
        val window = view.rootView.parent
        window.javaClass.getDeclaredMethod("ensureTouchMode", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(window, true)
        idle()
        assertTrue("In touch mode", view.isInTouchMode)
    }

    /**
     * Focused from a keyboard, out of touch mode, the chart is drawn under Android's focus highlight: the
     * theme's selectableItemBackground, focused, in its colorControlHighlight, which fades in from the
     * first frame drawn focused (charts/focused-light.png and focused-dark.png, recorded from the chart as a
     * View). A finger on the screen puts the window back into touch mode, and the chart is drawn without it.
     */
    @Test fun aChartFocusedFromAKeyboardIsDrawnUnderTheFocusHighlight() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        val themes = listOf(
            Triple("light", R.style.AuroraLight, light),
            Triple("dark", R.style.AuroraDark, AuroraTheme.dark()),
        )
        for ((name, theme, palette) in themes) {
            val context = ContextThemeWrapper(activity, theme)
            val chart = LoneChart(context, frame, ChartType.VALUE, palette, 0, listener)
            val cell = FrameLayout(activity).apply { setBackgroundColor(palette.background) }
            cell.addView(chart, FrameLayout.LayoutParams(-1, -1))
            activity.setContentView(
                FrameLayout(activity).apply { addView(cell, FrameLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT)) },
            )
            idle()
            after(SETTLED_MS)
            val rest = pixels(drawn(cell))
            // A keyboard takes the screen out of touch mode.
            assertTrue(chart.requestFocusFromTouch())
            drawn(cell)
            after(SETTLED_MS)
            val focused = drawn(cell)
            out?.let { dir ->
                FileOutputStream(File(dir, "focused-$name.png")).use {
                    focused.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            val recorded = javaClass.classLoader!!.getResourceAsStream("charts/focused-$name.png")
                ?.use { BitmapFactory.decodeStream(it) }
            if (recorded == null) {
                wrong += "$name: not recorded"
            } else if (DrawnPictures.keepIfDifferent("PerformanceChartTest-focused-$name", recorded, focused) != null) {
                wrong += "$name: drawn differently"
            }
            touchMode(chart)
            drawn(cell)
            after(SETTLED_MS)
            assertArrayEquals("$name: in touch mode, without the highlight", rest, pixels(drawn(cell)))
        }
        // Not recorded yet: run with SCREENS_OUT=<dir> and copy focused-*.png to charts/.
        assertEquals("Focused charts drawn differently", emptyList<String>(), wrong)
    }

    /**
     * The focus highlight is drawn over the chart at full strength while the chart is faint, as Android drew
     * it over the chart's View: where the chart leaves the cell's background, a faint focused chart is drawn
     * as an opaque focused one.
     */
    @Test fun theFocusHighlightIsDrawnAtFullStrengthOverAFaintChart() {
        val themes = listOf(
            Triple("light", R.style.AuroraLight, light),
            Triple("dark", R.style.AuroraDark, AuroraTheme.dark()),
        )
        for ((name, theme, palette) in themes) {
            val chart = LoneChart(
                ContextThemeWrapper(activity, theme), frame, ChartType.VALUE, palette, 0, listener,
            )
            val cell = FrameLayout(activity).apply { setBackgroundColor(palette.background) }
            cell.addView(chart, FrameLayout.LayoutParams(-1, -1))
            activity.setContentView(
                FrameLayout(activity).apply { addView(cell, FrameLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT)) },
            )
            idle()
            after(SETTLED_MS)
            val opaque = pixels(drawn(cell))
            chart.startFaint(FAINT)
            settle()
            val faint = pixels(drawn(cell))
            val background = opaque.indices.filter { opaque[it] == faint[it] }
            assertTrue("$name: the chart is drawn fainter", background.size < opaque.size)
            assertTrue("$name: the chart leaves the background", background.size > opaque.size / 4)
            assertTrue(chart.requestFocusFromTouch())
            drawn(cell)
            after(SETTLED_MS)
            val focusedFaint = pixels(drawn(cell))
            chart.settle()
            settle()
            val focusedOpaque = pixels(drawn(cell))
            assertEquals("$name: highlighted", 0, background.count { focusedOpaque[it] == opaque[it] })
            assertEquals(
                "$name: highlighted as over an opaque chart",
                0,
                background.count { focusedFaint[it] != focusedOpaque[it] },
            )
        }
    }

    @Test fun aScreenReaderHearsWhatTheChartShowsAndHowToUseIt() {
        val descriptions = TYPES.map { type -> UiNodes.all(shown(chart(type))).map { it.description } }
        assertEquals(
            listOf(
                "График стоимости и вложенной суммы",
                "График прибыли и убытка в долларах",
                "График доходности в процентах",
                "График цены монеты с ценой безубыточности и покупками",
            ).map { listOf("$it. Коснитесь графика или используйте стрелки, чтобы выбрать дату.") },
            descriptions,
        )
        AppLanguage.use(true)
        val english = UiNodes.all(shown(chart(ChartType.VALUE))).single().description
        assertFalse("In English: $english", english.any { it in 'а'..'я' })
        var clicks = 0
        val chart = chart(ChartType.PRICE)
        chart.setOnClickListener { clicks++ }
        assertTrue(UiNodes.all(shown(chart)).single().click())
        assertEquals(1, clicks)
    }

    private companion object {
        const val RECORDED = "charts/charts.png"
        const val CELL_WIDTH = 540
        const val CELL_HEIGHT = 330
        const val SETTLED_MS = 1000L
        const val FAINT = .28f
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
        val TYPES = ChartType.values().toList()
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

/**
 * The chart alone in a view, as its own view (PerformanceChartView) held it before the chart's block (ChartBlock)
 * drew it under its readout: [HistoryChart] as big as the view, a tap or a screen reader's click clicking the view,
 * every finger down told to [onFingerDown]'s action. The pictures of the chart were recorded so.
 */
private class LoneChart(
    context: Context,
    frame: PerformanceSeries.Frame,
    type: ChartType,
    palette: AuroraTheme.Palette,
    selectedAt: Long,
    listener: ChartState.Listener,
) : AbstractComposeView(context) {
    val state = ChartState(context, frame, type, palette, selectedAt, listener)
    private var fingerDown: () -> Unit = {}

    fun onFingerDown(action: () -> Unit) {
        fingerDown = action
    }

    fun animateIn(millis: Long) = state.animateIn(millis)

    fun startFaint(faint: Float) = state.startFaint(faint)

    fun settle() = state.settle()

    fun selectedPoint(): PerformanceSeries.Point? = state.selectedPoint()

    @Composable override fun Content() {
        HistoryChart(state, Modifier.fillMaxSize(), { fingerDown() }) { performClick() }
    }
}
