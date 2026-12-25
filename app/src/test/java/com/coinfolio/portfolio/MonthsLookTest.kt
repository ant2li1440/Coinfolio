package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.ui.analytics.AnalyticsState
import com.coinfolio.portfolio.ui.analytics.Months
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Прибыль по месяцам» of «Аналитика», pixel for pixel as the screen shows it: fourteen months over two years (the
 * bars of the last twelve on both sides of the zero line, the year under the first bar and under January, two
 * columns of the table, two months after «≈» with the line that explains it), in the light and dark themes and in
 * English; more than four years (the latest three columns seen, the earlier ones out of sight); a history of one
 * month; and months that all took from the result (the bars down from the top, the smallest still a bar). Recorded
 * in months/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class MonthsLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    /** What each month added to the result, and the looks it is recorded in («light-ru»). */
    private class Scene(val name: String, val months: List<MonthProfit>, val looks: List<String>)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The months of [scene] on a page of [palette], between the page's sides, as the screen shows it. */
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        val made = scene.months.sumOf { it.profit }
        val state = AnalyticsState(false, PAID, PAID + made, made, emptyList(), emptyList(), months = scene.months)
        val view = ComposeView(activity).apply {
            setContent {
                Column(Modifier.fillMaxWidth().background(Color(palette.background)).padding(horizontal = SIDE_DP.dp)) {
                    Months(state, palette)
                }
            }
        }
        val wrap = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        activity.setContentView(view, wrap)
        settle()
        val screen = drawn(activity.window.decorView)
        val place = IntArray(2).also(view::getLocationInWindow)
        return Bitmap.createBitmap(screen, place[0], place[1], view.width, view.height)
    }

    /** The whole window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Draws [scene] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, scene: Scene, palette: AuroraTheme.Palette, out: File?): String? {
        val drawn = show(scene, palette)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("MonthsLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun theMonthsAreDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for (scene in SCENES) for (look in scene.looks) {
            AppLanguage.use(look.endsWith("-en"))
            val palette = if (look.startsWith("dark")) AuroraTheme.dark() else AuroraTheme.light()
            compare("$look-${scene.name}", scene, palette, out)?.let { wrong += it }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to months/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    /** The app's language is the tests' own again. */
    @After fun russian() = AppLanguage.use(false)

    private companion object {
        /** Where the pictures are recorded: one for each state and look, as `light-ru-year.png`. */
        const val FOLDER = "months"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The money put into the portfolio. */
        const val PAID = 30_000.0

        const val MONTHS_IN_YEAR = 12

        /** [profits], a month each, from [month] of [year] on; those at [approximate] (from 0) are approximate. */
        fun from(year: Int, month: Int, profits: List<Double>, approximate: Set<Int> = emptySet()) =
            profits.mapIndexed { index, profit ->
                val at = year * MONTHS_IN_YEAR + (month - 1) + index
                MonthProfit(at / MONTHS_IN_YEAR, at % MONTHS_IN_YEAR + 1, profit, index in approximate)
            }

        /** July 2024 to August 2025; February and March 2025 are approximate, and May changed nothing. */
        val YEAR = from(
            2024, 7,
            listOf(1_200.0, -800.0, 2_500.0, 3_100.0, -4_200.0, 600.0, 1_800.0, -2_300.0, 5_200.45, 2_400.0, 0.0,
                -1_500.0, 900.0, 3_300.0),
            setOf(7, 8),
        )

        /** March 2022 to June 2026: amounts that go up and down, some of them large. */
        val YEARS = from(2022, 3, (0 until 52).map { (it * 7_919 % 9_000 - 3_500) * (1 + it % 4) + it / 100.0 })

        /** Losses, the last of them too small to see beside the largest: it is still a bar. */
        val LOSSES = listOf(-500.0, -1_200.0, -300.0, -2_500.0, -800.0, -10.0)

        val SCENES = listOf(
            Scene("year", YEAR, listOf("light-ru", "dark-ru", "light-en")),
            Scene("years", YEARS, listOf("light-ru")),
            Scene("first", from(2026, 6, listOf(4_200.0)), listOf("light-ru")),
            Scene("losses", from(2026, 1, LOSSES), listOf("dark-ru")),
        )
    }
}
