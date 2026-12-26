package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.domain.PerformanceSeries
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The history chart's value axis at its extremes, drawn as recorded in charts/shapes.png: a fall of 80% on an axis
 * down to -100%, its line clear of the plot's bottom; a gain of 90% on one up to +100%; a return wobbling a few
 * tenths of a percent around zero calm in the plot's middle; a value hardly moving drawn as the gentle line it is;
 * a holding 78% down for the whole period as return, profit and value, the plot between the line and zero (or the
 * money put in) in one see-through colour all the way; and the same value with no valuation at the start and in
 * the middle: the plot starts at the first date known and a dashed bridge joins the sides of the gap.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class ChartShapesTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val palette = AuroraTheme.palette(activity)

    @Before fun russian() = AppLanguage.use(false)

    @After fun close() {
        controller.pause().stop().destroy()
    }

    @Test fun extremesAreDrawnAsRecorded() {
        val cells = listOf(
            drawn(ChartType.RETURN) { t -> PUT_IN * (1 - FALL * t) * (1 + WOBBLE * sin(WAVES * PI * t)) },
            drawn(ChartType.RETURN) { t -> PUT_IN * (1 + GAIN * t) * (1 + WOBBLE * sin(WAVES * PI * t)) },
            drawn(ChartType.RETURN) { t -> PUT_IN + CALM * sin(WAVES * PI * t) },
            drawn(ChartType.VALUE) { t -> PUT_IN + CALM * sin(WAVES * PI * t) },
            drawn(ChartType.RETURN) { t -> PUT_IN * (1 - DEEP) * (1 + WOBBLE * sin(WAVES * PI * t)) },
            drawn(ChartType.PROFIT) { t -> PUT_IN * (1 - DEEP) * (1 + WOBBLE * sin(WAVES * PI * t)) },
            drawn(ChartType.VALUE) { t -> PUT_IN * (1 - DEEP) * (1 + WOBBLE * sin(WAVES * PI * t)) },
            drawn(ChartType.VALUE, KNOWN) { t -> PUT_IN * (1 - DEEP) * (1 + WOBBLE * sin(WAVES * PI * t)) },
        )
        val sheet = Bitmap.createBitmap(CELL_WIDTH * 2, CELL_HEIGHT * (cells.size / 2), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        for ((index, cell) in cells.withIndex()) {
            canvas.drawBitmap(cell, (index % 2) * CELL_WIDTH.toFloat(), (index / 2) * CELL_HEIGHT.toFloat(), null)
        }
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "shapes.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy shapes.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        val kept = DrawnPictures.keepIfDifferent("ChartShapesTest", recorded, sheet)
        assertNull("Drawn as recorded, not as $kept", kept)
    }

    /**
     * Four years of a jagged line, several days to a pixel, have the plot between the line and zero in one even
     * colour: no streaks, and as strong next to zero as next to the line.
     */
    @Test fun aJaggedLineOfYearsIsFilledEvenlyDownToZero() {
        // Between 25% and 55% down, jumping from day to day.
        val jagged = { t: Double -> PUT_IN * (JAGGED_TOP - JAGGED_SPAN * noise(t)) }
        val chart = drawn(ChartType.RETURN, days = YEARS_OF_DAYS, value = jagged)
        for (row in EVEN_ROWS) {
            val colours = EVEN_COLUMNS.map { chart.getPixel(it, row) }.toSet()
            assertEquals("One colour along the row $row, between zero and the line", 1, colours.size)
            assertNotEquals("The row $row is in colour", palette.background, colours.single())
        }
        val rows = EVEN_ROWS.map { chart.getPixel(EVEN_COLUMNS.first, it) }.toSet()
        assertEquals("As strong next to zero as farther down", 1, rows.size)
    }

    /** A number from 0 to 1 that jumps about as [t] goes, the same on every run. */
    private fun noise(t: Double): Double = (sin(t * NOISE_PACE) * NOISE_SCALE).let { it - floor(it) }

    @Test fun thePlotSpansTheDatesTheChartHasAValueFor() {
        val gaps = PerformanceChartPainter(activity, frame(KNOWN) { PUT_IN }, ChartType.VALUE, palette)
        gaps.layout(CELL_WIDTH, CELL_HEIGHT)
        // Nothing is known of the first fortnight: the plot's left edge is the first date that is known.
        assertEquals(FIRST_KNOWN, gaps.indexAt(0f))
        assertEquals(DAYS - 1, gaps.indexAt(CELL_WIDTH.toFloat()))
        val nothing = PerformanceChartPainter(activity, frame({ false }) { PUT_IN }, ChartType.VALUE, palette)
        nothing.layout(CELL_WIDTH, CELL_HEIGHT)
        // With no value at all the plot is the whole period, as before.
        assertEquals(0, nothing.indexAt(0f))
        assertEquals(DAYS - 1, nothing.indexAt(CELL_WIDTH.toFloat()))
    }

    /**
     * A chart of [type], CELL_WIDTH by CELL_HEIGHT, of a value [value] of the share of the period gone, known on
     * the days [known] says it is.
     */
    private fun drawn(
        type: ChartType,
        known: (Int) -> Boolean = { true },
        days: Int = DAYS,
        value: (Double) -> Double,
    ): Bitmap {
        val painter = PerformanceChartPainter(activity, frame(known, days, value), type, palette)
        painter.layout(CELL_WIDTH, CELL_HEIGHT)
        return Bitmap.createBitmap(CELL_WIDTH, CELL_HEIGHT, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(palette.background)
            painter.draw(Canvas(it), CELL_HEIGHT, days - 1, 1f)
        }
    }

    /**
     * [days] days of a holding PUT_IN was put into, worth [value] of the share of the period gone; a day [known]
     * says is not known has no valuation.
     */
    private fun frame(
        known: (Int) -> Boolean,
        days: Int = DAYS,
        value: (Double) -> Double,
    ): PerformanceSeries.Frame {
        val first = LocalDate.parse("2025-01-01").toEpochDay() * DAY_MS
        val points = (0 until days).map { day ->
            val worth = value(day / (days - 1.0)).takeIf { known(day) }
            PerformanceSeries.Point(
                first + (day + 1) * DAY_MS, worth, PUT_IN, PUT_IN, 0.0, (worth ?: PUT_IN) / PUT_IN,
                worth?.div(COINS), PUT_IN / COINS, COINS, PUT_IN, emptyList(), emptyList(), false,
            )
        }
        return PerformanceSeries.Frame(points, emptyList(), first, first + days * DAY_MS, false)
    }

    private companion object {
        const val RECORDED = "charts/shapes.png"
        const val CELL_WIDTH = 540
        const val CELL_HEIGHT = 330
        const val DAYS = 90
        const val DAY_MS = 86_400_000L
        const val PUT_IN = 1000.0
        const val COINS = 10.0

        /** The fall and the gain over the period, as shares of the money put in. */
        const val FALL = 0.8
        const val GAIN = 0.9

        /** A holding that stays this share of the money put in below it for the whole period. */
        const val DEEP = 0.78

        /** The days a chart with gaps knows: none of the first fortnight, and none of a month in the middle. */
        const val FIRST_KNOWN = 14
        val KNOWN = { day: Int -> day >= FIRST_KNOWN && day !in 40..69 }

        /** The wobble along them, as a share of the value; how many half waves; a calm wobble, in dollars. */
        const val WOBBLE = 0.04
        const val WAVES = 9
        const val CALM = 3.0

        /** Four years of days; the jagged line's highest value and how far under it the line jumps, of PUT_IN. */
        const val YEARS_OF_DAYS = 1461
        const val JAGGED_TOP = 0.75
        const val JAGGED_SPAN = 0.3
        const val NOISE_PACE = 12_989.8
        const val NOISE_SCALE = 43_758.5453

        /**
         * Rows of a cell between zero (the plot's top, at 50) and 25% down on an axis to -100% (at 113), clear of
         * both grid lines; the columns of the plot clear of its edges and of the line and dot of the day shown.
         */
        val EVEN_ROWS = listOf(60, 80, 100)
        val EVEN_COLUMNS = 70..500
    }
}
