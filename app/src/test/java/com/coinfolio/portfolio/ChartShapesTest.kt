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
import kotlin.math.sin
import org.junit.After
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
 * tenths of a percent around zero calm in the plot's middle; a value hardly moving drawn as the gentle line it is.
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
        )
        val sheet = Bitmap.createBitmap(CELL_WIDTH * 2, CELL_HEIGHT * 2, Bitmap.Config.ARGB_8888)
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

    /** A chart of [type], CELL_WIDTH by CELL_HEIGHT, of a value [value] of the share of the period gone. */
    private fun drawn(type: ChartType, value: (Double) -> Double): Bitmap {
        val painter = PerformanceChartPainter(activity, frame(value), type, palette)
        painter.layout(CELL_WIDTH, CELL_HEIGHT)
        return Bitmap.createBitmap(CELL_WIDTH, CELL_HEIGHT, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(palette.background)
            painter.draw(Canvas(it), CELL_HEIGHT, DAYS - 1, 1f)
        }
    }

    /** DAYS days of a holding PUT_IN was put into, worth [value] of the share of the period gone. */
    private fun frame(value: (Double) -> Double): PerformanceSeries.Frame {
        val first = LocalDate.parse("2025-01-01").toEpochDay() * DAY_MS
        val points = (0 until DAYS).map { day ->
            val worth = value(day / (DAYS - 1.0))
            PerformanceSeries.Point(
                first + (day + 1) * DAY_MS, worth, PUT_IN, PUT_IN, 0.0, worth / PUT_IN, worth / COINS,
                PUT_IN / COINS, COINS, PUT_IN, emptyList(), emptyList(), false,
            )
        }
        return PerformanceSeries.Frame(points, emptyList(), first, first + DAYS * DAY_MS, false)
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

        /** The wobble along them, as a share of the value; how many half waves; a calm wobble, in dollars. */
        const val WOBBLE = 0.04
        const val WAVES = 9
        const val CALM = 3.0
    }
}
