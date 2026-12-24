package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Companion.COIN
import com.coinfolio.portfolio.HistoryScreen.Companion.PERIOD
import com.coinfolio.portfolio.HistoryScreen.Page
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The whole history panel in the real MainActivity, pixel for pixel as the screen shows it, from the periods to
 * its last button: on the «История» page (the portfolio's and a coin's), on a coin's page under «История» and on
 * «Аналитика» under «История портфеля»; with the portfolio's value, profit in dollars and in percent, a period of
 * hours that has no prices yet, the amounts hidden and the chart still being calculated. In the light and dark
 * themes, in English and in larger type. How each chart type draws itself is PerformanceChartTest's.
 *
 * The panel's parts are each recorded by tests of their own (HistoryNotesLookTest, PriceStatusLookTest,
 * ChartReadoutLookTest, PerformanceChartTest); here they are recorded together, as they stand one under another,
 * so the panel can be drawn another way (as one Compose view) and shown to look the same.
 *
 * The app is HistoryScreen's: its prices and clock are fixed, so the pictures do not depend on today.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h1200dp-xxhdpi") // tall enough for the whole panel at larger type
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HistoryPanelLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }

    /**
     * A panel in a state: the [page] it is on, the coin whose history it is ([coin], null for the portfolio), what
     * is [set] before it is drawn, and whether the chart's calculation is [held] so it never answers.
     */
    private class Scene(
        val name: String,
        val page: Page = Page.HISTORY,
        val coin: String? = null,
        val set: Map<String, Any?> = emptyMap(),
        val held: Boolean = false,
    )

    @After fun stop() = screen.stop()

    /** The page of [scene] drawn once its chart is calculated (or while it is, with the calculation held). */
    private fun draw(scene: Scene) = screen.open(scene.page, scene.coin, scene.set, scene.held, ::settle)

    /**
     * Draws [scene] and returns its panel (with the title over it, or in its card), as the screen shows it. The
     * panel stands as far under the view over it as its page placed it: the card 12dp on «История», the title 20dp
     * on a coin's page and 22dp on «Аналитика».
     */
    private fun show(scene: Scene): Bitmap {
        draw(scene)
        val shown = shownPanel(screen.fixture, shownText(PERIOD))
        assertTrue("${scene.name}: the periods in the history panel", shown != null)
        shown!!
        val gap = GAPS.getValue(scene.page)
        assertEquals("${scene.name}: ${gap}dp under what is over it", dp(gap), shown.gapOver())
        shown.show(shown.bounds)
        settle()
        val window = drawn(screen.fixture.activity.window.decorView)
        val at = shown.bounds
        assertTrue("${scene.name}: the panel is on screen", at.top >= 0 && at.bottom <= window.height)
        return Bitmap.createBitmap(window, at.left, at.top, at.width(), at.height())
    }

    /** [value] dp in whole pixels, as ViewKit.dp. */
    private fun dp(value: Int) =
        maxOf(1, Math.round(value * screen.fixture.activity.resources.displayMetrics.density))

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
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
    private fun compare(name: String, scene: Scene, out: File?): String? {
        val drawn = show(scene)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("HistoryPanelLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** Draws [scenes] in each of [runs] ([look] names the type) and holds each against its recorded picture. */
    private fun check(runs: List<Pair<String, Boolean>>, scenes: List<Scene>, look: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            screen.start(theme, english)
            for (scene in scenes) {
                val name = "$theme-${if (english) "en" else "ru"}$look-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to history-panel/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyPanelIsDrawnAsRecorded() = check(RUNS, SCENES)

    @Test
    @Config(fontScale = LARGER_TYPE)
    fun largerTypeIsDrawnAsRecorded() = check(listOf("light" to false), LARGER_SCENES, "-larger")

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-portfolio.png`. */
        const val FOLDER = "history-panel"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        const val LARGER_TYPE = 1.3f

        /** The days of a chart stretched between a month and three months. */
        const val STRETCHED_DAYS = 45
        const val PAST_DAYS = 60

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** How far under the view over it each page places the history panel, in dp. */
        val GAPS = mapOf(Page.HISTORY to 12, Page.COIN to 20, Page.ANALYTICS to 22)

        val SCENES = listOf(
            Scene("portfolio"),
            Scene(
                "portfolio profit",
                set = mapOf("historicalHorizon" to "1y", "portfolioChart" to ChartType.PROFIT),
            ),
            Scene(
                "portfolio return",
                set = mapOf(
                    "historicalHorizon" to "1y",
                    "portfolioChart" to ChartType.PROFIT,
                    "profitPercent" to true,
                ),
            ),
            Scene("portfolio day", set = mapOf("historicalHorizon" to "1d")),
            // Two fingers have stretched the chart to 45 days: none of the periods is the chosen one.
            Scene("portfolio stretched", set = mapOf("historicalWindow" to STRETCHED_DAYS)),
            // And left the past on it: 45 days that end 60 days before today, the close of the last in the readout.
            Scene(
                "portfolio past",
                set = mapOf("historicalWindow" to STRETCHED_DAYS, "historicalBack" to PAST_DAYS),
            ),
            Scene("coin", coin = COIN),
            Scene("coin page", Page.COIN, COIN),
            Scene("analytics", Page.ANALYTICS),
            Scene("hidden", set = mapOf("balancesHidden" to true)),
            Scene("preparing", held = true),
        )

        val LARGER_SCENES = listOf(
            Scene("portfolio"),
            Scene("coin page", Page.COIN, COIN),
            Scene("preparing", held = true),
        )
    }
}
