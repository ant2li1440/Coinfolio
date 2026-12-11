package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.data.HistoricalPriceClient
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.LongSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
 * The lines under a history chart in the real MainActivity, pixel for pixel as the screen shows them: what the
 * chart shows (value, profit in dollars and in percent, a coin's price), the sources of the past prices and how
 * their download went (done, the API limit with the time of the next try, the source unavailable, ranges left to
 * check, no network: each with «Повторить загрузку») or is going (checking the cache, then the batches checked). On
 * one month, where the fixture's quotes have no gaps. In the light and dark themes and in English. Each state is
 * recorded in status/, so the lines can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HistoryStatusLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /**
     * A history page in a state: what is [set] before it is drawn (the charts' and the download's fields), the coin
     * whose history it is ([coin], null for the portfolio's) and whether a download is [running]. The picture
     * starts at the line [note] (the chart's explanation, or the sources for a state of the download) and ends
     * with the lines under the chart.
     */
    private class Scene(
        val name: String,
        val note: String,
        val set: Map<String, Any?> = emptyMap(),
        val coin: String? = null,
        val running: Boolean = false,
    )

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
        // The charts are calculated anew each hour: with their clock held, a new hour does not recalculate them.
        val now = System.currentTimeMillis()
        fixture.set("chartClock", LongSupplier { now })
        // The coin's history is read from the disk before the page shows it.
        recorder().forAsset(COIN)
        diskRead()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
    }

    private fun recorder() = fixture.invoke("recorder") as BalanceRecorder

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
            // The page's Compose view stays and shows the page drawn again in a frame to come.
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(WAIT_MS)
        }
        assertTrue("Ready in time", ready())
    }

    /**
     * The view that shows [text]: a text view, or the Compose view that draws it (a chart's block draws its
     * explanation under the chart).
     */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The page of [scene] drawn once its chart is calculated. */
    private fun draw(scene: Scene) {
        for ((name, value) in CLEAR + scene.set) fixture.set(name, value)
        // A download that runs (its cancellation is kept) is not started again by the page: none really runs here.
        fixture.set("historyDownload", if (scene.running) HistoricalPriceClient.Cancellation() else null)
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", scene.coin)
        fixture.set("selectedSection", "history")
        fixture.invoke("render")
        settle()
        // The chart is calculated off the main thread, then the page is drawn again with it.
        waitFor { holding(fixture.activity.window.decorView, shownText(PREPARING)) == null }
        settle()
    }

    /**
     * Draws [scene] and returns its note and the lines under the chart after it, down to the last line or the button
     * under them, as the screen shows them.
     */
    private fun show(scene: Scene): Bitmap {
        draw(scene)
        val note = shownText(scene.note)
        val shown = shownPanel(fixture, note)
        assertTrue("${scene.name}: «$note» in the history panel", shown != null)
        shown!!
        val y = shown.bounds.top
        val line = shown.texts().first { it.value == note }.bounds
        // The note's line starts its spacing (KitSpaced) above its text: right under the chart, or under the
        // explanation as the first of the lines under the chart.
        val top = line.top - y - Math.round(SPACING_DP * fixture.activity.resources.displayMetrics.density)
        // The lines end with the last of them (their place ends with them), or with the button under them, their last
        // control (the space under a button is not its). The page's own lines follow them in the panel.
        val status = shown.panel.status!!
        val last = shown.controlsOf(status).lastOrNull()
        val end = (if (last != null && last.top > line.top) last.bottom else shown.placeOf(status).bottom) - y
        val height = end - top
        shown.show(shown.rows(top, height))
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val rows = shown.rows(top, height)
        assertTrue("${scene.name}: the note is on screen", rows.top >= 0 && rows.bottom <= screen.height)
        // Within the card the panel is drawn in, if it has one: the edges and spacing of the card are not the lines'.
        val inside = shown.inside
        return Bitmap.createBitmap(screen, inside.left, rows.top, inside.width(), height)
    }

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
        val kept = DrawnPictures.keepIfDifferent("HistoryStatusLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyNoteIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to status/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-value.png`. */
        const val FOLDER = "status"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        /** A note (KitSpaced) has this much space over and under its text. */
        const val SPACING_DP = 5
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        const val COIN = "bitcoin"

        /** When the API limit lets the download try again: 1 January 2026, 12:00 UTC. */
        const val RETRY_AT = 1_767_268_800_000L

        /**
         * The page as the fixture leaves it, on one month: the value chart, profit in dollars, the download done
         * and online.
         */
        val CLEAR = mapOf<String, Any?>(
            "purchasesLoaded" to true,
            "balancesHidden" to false,
            "historicalHorizon" to "1m",
            "portfolioChart" to ChartType.VALUE,
            "coinChart" to ChartType.PRICE,
            "profitPercent" to false,
            "historyStatus" to AutomaticHistory.Status.DONE,
            "historyRetryAt" to 0L,
            "historyOffline" to false,
            "historyPages" to 0,
        )

        const val PREPARING = "Подготавливаем историю…"

        const val VALUE = "Пунктир — вложенная сумма. Зелёная зона — прибыль, красная — убыток."
        const val SOURCES = "Источники: Binance, Coinbase, CoinGecko · дни по UTC"

        val SCENES = listOf(
            Scene("value", VALUE),
            Scene(
                "profit",
                "Прибыль = стоимость − вложено. Докупки не дают скачков.",
                mapOf("portfolioChart" to ChartType.PROFIT),
            ),
            Scene(
                "return",
                "Прибыль в процентах от вложенных денег. Докупки не дают скачков.",
                set = mapOf("portfolioChart" to ChartType.PROFIT, "profitPercent" to true),
            ),
            Scene(
                "coin price",
                "Точки — ваши покупки. Цена выше линии безубыточности — позиция в плюсе.",
                coin = COIN,
            ),
            Scene(
                "limit",
                SOURCES,
                set = mapOf("historyStatus" to AutomaticHistory.Status.LIMIT, "historyRetryAt" to RETRY_AT),
            ),
            Scene("retry", SOURCES, set = mapOf("historyStatus" to AutomaticHistory.Status.RETRY)),
            Scene("continue", SOURCES, set = mapOf("historyStatus" to AutomaticHistory.Status.CONTINUE)),
            Scene("offline", SOURCES, set = mapOf("historyOffline" to true)),
            Scene("checking", SOURCES, running = true),
            Scene("batches", SOURCES, set = mapOf("historyPages" to 3), running = true),
        )
    }
}
