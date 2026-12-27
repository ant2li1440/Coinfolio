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
import com.coinfolio.portfolio.ui.analytics.MonthsWindow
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
 * month; and months that all took from the result (the bars down from the top, the smallest still a bar). Over the
 * bars, which months they show and what those made together; under them, that two fingers show others. Then the
 * bars as two fingers leave them: two years (a name under every third bar), a year and a half that ended a year ago,
 * the whole of more than four years (a name each half-year) and the fewest, three months. Recorded in months/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class MonthsLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    /**
     * What each month added to the result, the looks it is recorded in («light-ru») and which months the bars show
     * ([shown]: the last twelve unless two fingers chose others).
     */
    private class Scene(
        val name: String,
        val months: List<MonthProfit>,
        val looks: List<String>,
        val shown: MonthsWindow = MonthsWindow.LAST_YEAR,
    )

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
        val view = put(scene, palette)
        val screen = drawn(activity.window.decorView)
        val place = IntArray(2).also(view::getLocationInWindow)
        return Bitmap.createBitmap(screen, place[0], place[1], view.width, view.height)
    }

    /** Puts the months of [scene] on a page of [palette] in the window: the view that shows them. */
    private fun put(scene: Scene, palette: AuroraTheme.Palette): View {
        val made = scene.months.sumOf { it.profit }
        val state = AnalyticsState(false, PAID, PAID + made, made, emptyList(), emptyList(), months = scene.months)
        val view = ComposeView(activity).apply {
            setContent {
                Column(Modifier.fillMaxWidth().background(Color(palette.background)).padding(horizontal = SIDE_DP.dp)) {
                    Months(state, palette, scene.shown)
                }
            }
        }
        val wrap = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        activity.setContentView(view, wrap)
        settle()
        return view
    }

    /** The line over the bars when they show the months [shown] of [months]: how long they are and which. */
    private fun line(months: List<MonthProfit>, shown: MonthsWindow): String {
        val view = put(Scene("line", months, emptyList(), shown), AuroraTheme.light())
        return UiNodes.texts(view, whole = true).map { it.value }.first { " · " in it }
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

    /**
     * How long the months of the bars are is said as a person would: months up to a year, then years, a half of a
     * year as a number («1,5 года»), anything else as years and months; then the first month and the last.
     */
    @Test fun theLineOverTheBarsSaysHowLongTheMonthsAre() {
        AppLanguage.use(false)
        val russian = mapOf(
            MonthsWindow(MonthsWindow.LEAST, 0) to "3 месяца · апр 2026 – июн 2026",
            MonthsWindow(5, 0) to "5 месяцев · фев 2026 – июн 2026",
            MonthsWindow(MONTHS_IN_YEAR, 0) to "1 год · июл 2025 – июн 2026",
            MonthsWindow(MONTHS_IN_YEAR + 1, 0) to "1 год 1 месяц · июн 2025 – июн 2026",
            MonthsWindow(YEAR_AND_HALF, MONTHS_IN_YEAR) to "1,5 года · янв 2024 – июн 2025",
            MonthsWindow(TWO_YEARS, 0) to "2 года · июл 2024 – июн 2026",
            MonthsWindow(TWO_YEARS + HALF_YEAR, 0) to "2,5 года · янв 2024 – июн 2026",
            MonthsWindow(YEARS.size, 0) to "4 года 4 месяца · мар 2022 – июн 2026",
            // More than the history has: all of it.
            MonthsWindow(YEARS.size + MONTHS_IN_YEAR, 0) to "4 года 4 месяца · мар 2022 – июн 2026",
        )
        assertEquals(russian, russian.mapValues { line(YEARS, it.key) })
        assertEquals("One month has no other to reach", "1 месяц · июн 2026",
            line(from(2026, 6, listOf(4_200.0)), MonthsWindow.LAST_YEAR))
        AppLanguage.use(true)
        val english = mapOf(
            MonthsWindow(MONTHS_IN_YEAR + 1, 0) to "1 year 1 month · Jun 2025 – Jun 2026",
            MonthsWindow(YEAR_AND_HALF, 0) to "1.5 years · Jan 2025 – Jun 2026",
            MonthsWindow(TWO_YEARS, 0) to "2 years · Jul 2024 – Jun 2026",
        )
        assertEquals(english, english.mapValues { line(YEARS, it.key) })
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
        const val TWO_YEARS = 24
        const val YEAR_AND_HALF = 18
        const val HALF_YEAR = 6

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
            Scene("two-years", YEARS, listOf("light-ru", "light-en"), MonthsWindow(TWO_YEARS, 0)),
            Scene("earlier", YEARS, listOf("dark-ru"), MonthsWindow(YEAR_AND_HALF, MONTHS_IN_YEAR)),
            Scene("all", YEARS, listOf("light-ru"), MonthsWindow(YEARS.size, 0)),
            Scene("fewest", YEARS, listOf("light-ru"), MonthsWindow(MonthsWindow.LEAST, 0)),
        )
    }
}
