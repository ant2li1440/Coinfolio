package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.LocalDate
import java.util.Random
import java.util.TimeZone
import java.util.function.LongSupplier
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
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
 * Every price, the time of the prices and the chart's clock are fixed (1 July 2026, on a clock in UTC), so the
 * pictures do not depend on today.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h1200dp-xxhdpi") // tall enough for the whole panel at larger type
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HistoryPanelLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()
    private val zone: TimeZone = TimeZone.getDefault()

    /** How the charts are calculated in this activity, so a scene that holds the calculation can give it back. */
    private lateinit var calculation: Any

    /** Where a panel is: the «История» page ([coin] null for the portfolio's), a coin's page or «Аналитика». */
    private enum class Page { HISTORY, COIN, ANALYTICS }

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

    @Before fun utc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio at fixed prices. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
        // The refresh the activity starts is stopped and no other starts by itself: the prices stay as set here.
        quotes().detach()
        quotes().auto = false
        quotes().replace(QUOTES, quotes().ranks, QUOTE_TIME)
        fixture.set("dailyHistory", daily())
        fixture.set("chartClock", LongSupplier { NOW })
        calculation = fixture.get("reconstructionWork")
        // A coin's history page is shown only for a coin with a history on the device: it is read before a scene.
        recorder().forAsset(COIN)
        diskRead()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
        TimeZone.setDefault(zone)
    }

    private fun quotes() = fixture.invoke("quotesModel") as QuotesViewModel

    private fun recorder() = fixture.invoke("recorder") as BalanceRecorder

    private fun charts() = fixture.invoke("history") as HistoryCharts

    /**
     * The daily prices of the fixture's coins from 1 October 2025 to the day before [NOW], a walk from where each
     * was bought to its price now: the same on every run and every day.
     */
    private fun daily(): Map<String, Map<String, Double>> {
        val random = Random(SEED)
        val end = LocalDate.parse(TODAY)
        return WALKS.mapValues { (coin, start) ->
            val series = LinkedHashMap<String, Double>()
            var price = start
            var day = LocalDate.parse(FIRST_DAY)
            while (day.isBefore(end)) {
                price *= 1 + random.nextGaussian() * STEP + DRIFT
                series[day.toString()] = price
                day = day.plusDays(1)
            }
            // The walk ends at the price now, so the last day joins the line's live end.
            val scale = QUOTES.getValue(coin) / price
            series.mapValues { it.value * scale }
        }
    }

    /** Waits until what was read from the disk has arrived: the disk works one task at a time, in order. */
    private fun diskRead() {
        val app = AppContainer.of(fixture.activity)
        var done = false
        app.historyDisk.submit(app.scope, { 0 }) { done = true }
        waitFor { done }
    }

    /**
     * Runs the main thread until [ready], in real time: the history is read and calculated off it, and the page
     * is drawn again a moment after the calculation answers (so the main thread's clock moves on too).
     */
    private fun waitFor(ready: () -> Boolean) {
        var waited = 0
        while (!ready() && waited++ < WAIT_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WAIT_MS))
            Thread.sleep(WAIT_MS)
        }
        assertTrue("Ready in time", ready())
    }

    /** The view that shows [text] on its own: a text view, or the Compose view that draws it. */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is ComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The page of [scene] drawn once its chart is calculated (or while it is, with the calculation held). */
    private fun draw(scene: Scene) {
        for ((name, value) in CLEAR + scene.set) fixture.set(name, value)
        fixture.set("reconstructionWork", if (scene.held) SerialWork(StandardTestDispatcher()) else calculation)
        fixture.set("calculatedAnalytics", null)
        charts().invalidate()
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", if (scene.page == Page.HISTORY) scene.coin else null)
        when (scene.page) {
            Page.HISTORY -> {
                fixture.set("selectedSection", "history")
                fixture.invoke("render")
            }
            Page.ANALYTICS -> {
                fixture.set("selectedSection", "analytics")
                fixture.invoke("render")
            }
            Page.COIN -> {
                fixture.set("selectedSection", "portfolio")
                fixture.invoke("openAsset", arrayOf(String::class.java), scene.coin)
            }
        }
        settle()
        if (!scene.held) {
            // The chart is calculated off the main thread, then the page is drawn again with it.
            waitFor { holding(fixture.get("content") as View, I18n.tr(PREPARING)) == null }
            settle()
        }
    }

    /** Draws [scene] and returns its panel (the view holding the periods), as the screen shows it. */
    private fun show(scene: Scene): Bitmap {
        draw(scene)
        val periods = holding(fixture.get("content") as View, I18n.tr(PERIOD))
        assertTrue("${scene.name}: the periods on the page", periods != null)
        val panel = periods!!.parent as View
        panel.requestRectangleOnScreen(Rect(0, 0, panel.width, panel.height), true)
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { panel.getLocationOnScreen(it) }
        assertTrue("${scene.name}: the panel is on screen", at[1] >= 0 && at[1] + panel.height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], panel.width, panel.height)
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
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
            start(theme, english)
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
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        const val LARGER_TYPE = 1.3f

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** The chart's clock: 1 July 2026, 12:00 UTC; the prices are a minute older. */
        const val TODAY = "2026-07-01"
        const val NOW = 1_782_907_200_000L
        const val QUOTE_TIME = NOW - 60_000L

        /** The prices now, and where each coin's daily walk starts (its first purchase price). */
        val QUOTES = mapOf(
            "bitcoin" to 68_400.0,
            "ethereum" to 3_140.0,
            "solana" to 152.0,
            "the-open-network" to 4.85,
            "chainlink" to 18.7,
        )
        val WALKS = mapOf(
            "bitcoin" to 58_000.0,
            "ethereum" to 2_800.0,
            "solana" to 130.0,
            "the-open-network" to 5.4,
            "chainlink" to 17.0,
        )
        const val FIRST_DAY = "2025-10-01"
        const val SEED = 7L
        const val STEP = 0.025
        const val DRIFT = 0.0006

        const val COIN = "bitcoin"
        const val PREPARING = "Подготавливаем историю…"

        /** The label of a period, on the panel whatever its state. */
        const val PERIOD = "1м"

        /** The portfolio loaded and shown, the history downloaded, online; the charts as a user first sees them. */
        val CLEAR = mapOf<String, Any?>(
            "purchasesLoaded" to true,
            "balancesHidden" to false,
            "historicalHorizon" to "1m",
            "portfolioChart" to PerformanceChartView.Type.VALUE,
            "coinChart" to PerformanceChartView.Type.PRICE,
            "profitPercent" to false,
            "historyStatus" to AutomaticHistory.Status.DONE,
            "historyRetryAt" to 0L,
            "historyOffline" to false,
            "historyPages" to 0,
            "historyDownload" to null,
        )

        val SCENES = listOf(
            Scene("portfolio"),
            Scene(
                "portfolio profit",
                set = mapOf("historicalHorizon" to "1y", "portfolioChart" to PerformanceChartView.Type.PROFIT),
            ),
            Scene(
                "portfolio return",
                set = mapOf(
                    "historicalHorizon" to "1y",
                    "portfolioChart" to PerformanceChartView.Type.PROFIT,
                    "profitPercent" to true,
                ),
            ),
            Scene("portfolio day", set = mapOf("historicalHorizon" to "1d")),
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
