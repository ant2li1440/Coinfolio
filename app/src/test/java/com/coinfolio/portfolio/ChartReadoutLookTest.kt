package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What a history chart says above itself about the date picked on it, pixel for pixel as the screen shows it: the
 * date (or «Сейчас · …») with the calendar, the figure of the chart in its colour and the facts of the date under
 * it. For the value, profit, return and price charts, a gain and a loss, a coin's own history, a price carried over
 * a gap and hidden amounts, on a history made up here (so it does not depend on today). In the light and dark
 * themes and in English. Each state is recorded in readout/, so the texts can be drawn another way (by Compose) and
 * shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class ChartReadoutLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private var hidden = false

    /**
     * A chart in a state: its [type], the coin whose history it is ([coin], null for the portfolio's), the date
     * picked on it ([at] picks it from the history; null is the latest) and the amounts [hidden].
     */
    private class Scene(
        val name: String,
        val type: ChartType,
        val coin: String? = null,
        val hidden: Boolean = false,
        val at: ((PerformanceSeries.Frame) -> Long)? = null,
    )

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the chart's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A panel drawing charts in [palette]. */
    private fun panel(palette: AuroraTheme.Palette): ChartPanel {
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }.apply { setPalette(palette) }
        return ChartPanel(activity, kit, motion, object : ChartPanel.Host {
            override fun amountsHidden() = hidden
            override fun symbols(ids: List<String>) = ids.joinToString(", ") { Portfolio.asset(it).symbol }
            override fun symbol(coin: String) = Portfolio.asset(coin).symbol
            override fun render() = Unit
            override fun show(dialog: android.app.Dialog) = Unit
        })
    }

    /** Draws [scene] on a card of [palette] and returns what is above the chart, as the screen shows it. */
    @Suppress("UNCHECKED_CAST")
    private fun show(scene: Scene, palette: AuroraTheme.Palette): Bitmap {
        hidden = scene.hidden
        val charts = panel(palette)
        val frame = (if (scene.coin == null) PORTFOLIO else COIN_HISTORY).frame(HORIZON)
        val scope = scene.coin ?: "portfolio"
        val key = "$scope/$HORIZON"
        scene.at?.let { pick ->
            val dates = ChartPanel::class.java.getDeclaredField("dates").apply { isAccessible = true }
            (dates.get(charts) as MutableMap<String, Long>)[key] = pick(frame)
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.card)
            val side = (SIDE_DP * resources.displayMetrics.density).toInt()
            setPadding(side, 0, side, 0)
        }
        activity.setContentView(card)
        card.addView(blockView(activity, charts.render(frame, scene.coin, key, scene.type)))
        settle()
        // The chart, as a screen reader meets it: the last control of its block, under the readout's calendar.
        val chart = UiNodes.all(card).last().bounds
        val density = activity.resources.displayMetrics.density
        assertEquals("${scene.name}: the chart", Math.round(CHART_DP * density), chart.height())
        val at = IntArray(2).also { card.getLocationOnScreen(it) }
        val above = chart.top - at[1] - Math.round(GAP_DP * density)
        assertTrue("${scene.name}: there is something above the chart", above > 0)
        val screen = drawn(activity.window.decorView)
        return Bitmap.createBitmap(screen, at[0], at[1], card.width, above)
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
        val kept = DrawnPictures.keepIfDifferent("ChartReadoutLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyReadoutIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            val palette = if (theme == "dark") AuroraTheme.dark() else AuroraTheme.light()
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, palette, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to readout/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-profit-gain.png`. */
        const val FOLDER = "readout"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val SIDE_DP = 16

        /** The chart is 220dp tall, 6dp under the readout (ChartBlock). */
        const val CHART_DP = 220
        const val GAP_DP = 6

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        const val HORIZON = "3m"
        const val DAY_MS = 86_400_000L

        /** The history ends on 1 March 2025, 12:00 UTC. */
        val NOW = LocalDate.parse("2025-03-01").toEpochDay() * DAY_MS + 12 * 3_600_000L

        /**
         * Two months of daily prices: bitcoin goes up and down by turns around 100, ether has three days without
         * a price in February (carried over from the day before).
         */
        private fun prices(): Map<String, Map<String, Double>> {
            val bitcoin = HashMap<String, Double>()
            val ether = HashMap<String, Double>()
            var d = LocalDate.parse("2025-01-01")
            var i = 0
            while (d.isBefore(LocalDate.parse("2025-03-01"))) {
                bitcoin[d.toString()] = 100.0 + (i % WAVE - WAVE / 2) * STEP
                if (d.toString() !in GAP) ether[d.toString()] = 50.0 + (i % WAVE) * STEP
                d = d.plusDays(1)
                i++
            }
            return mapOf("bitcoin" to bitcoin, "ethereum" to ether)
        }

        const val WAVE = 20
        const val STEP = 2.5
        val GAP = setOf("2025-02-10", "2025-02-11", "2025-02-12")

        val BUYS = listOf(
            Portfolio.Purchase("p1", "bitcoin", 1.0, 90.0, "2025-01-10", 90.0),
            Portfolio.Purchase("p2", "bitcoin", .5, 105.0, "2025-02-05", 52.5),
            Portfolio.Purchase("p3", "ethereum", 2.0, 60.0, "2025-01-15", 120.0),
        )

        fun series(coin: String?): PerformanceSeries = PerformanceSeries.build(
            BUYS, emptyList(), prices(), emptyMap(), mapOf("bitcoin" to 100.0, "ethereum" to 60.0),
            NOW - 60_000, NOW, coin,
        )

        val PORTFOLIO = series(null)
        val COIN_HISTORY = series("bitcoin")

        /** The end of the first day of [frame] after 1 February with a gain, or a loss when [gain] is false. */
        fun day(gain: Boolean): (PerformanceSeries.Frame) -> Long = { frame ->
            val from = LocalDate.parse("2025-02-01").toEpochDay() * DAY_MS
            frame.points.first { p ->
                val profit = p.profit()
                !p.live && p.at >= from && p.estimated.isEmpty() && profit != null && (profit > 0) == gain
            }.at
        }

        /** The end of a day of the gap in ether's prices. */
        val GAPPED: (PerformanceSeries.Frame) -> Long = { frame -> frame.points.first { it.estimated.isNotEmpty() }.at }

        val SCENES = listOf(
            Scene("value now", ChartType.VALUE),
            Scene("value day", ChartType.VALUE, at = day(gain = true)),
            Scene("profit gain", ChartType.PROFIT, at = day(gain = true)),
            Scene("profit loss", ChartType.PROFIT, at = day(gain = false)),
            Scene("return loss", ChartType.RETURN, at = day(gain = false)),
            Scene("estimated", ChartType.VALUE, at = GAPPED),
            Scene("coin price", ChartType.PRICE, coin = "bitcoin", at = day(gain = true)),
            Scene("hidden", ChartType.PROFIT, hidden = true, at = day(gain = false)),
        )
    }
}
