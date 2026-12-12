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
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.ui.UiText
import com.coinfolio.portfolio.ui.quotes.QuoteState
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
import java.util.function.LongSupplier
import kotlinx.coroutines.flow.MutableStateFlow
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
 * The quote status line under the history chart in the real MainActivity, pixel for pixel as the screen shows it
 * with «↻ Обновить цены и историю» under it: no prices yet, a refresh running, prices out of date, a refresh that
 * failed (alone, with the time of the prices, with the long message about coins nobody prices) and a failure while
 * the amounts are hidden, and prices that say where they came from (one source, and several). In the light and dark
 * themes and in English. The prices are as of 1 January 2026, 12:00 UTC, on a clock in UTC, so the line does not
 * depend on today. Each state is recorded in prices/, so the line can
 * be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PriceStatusLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()
    private val zone: TimeZone = TimeZone.getDefault()

    /**
     * The quotes in a state: the time of the prices ([time], 0 for none), a refresh [busy], its [error] (as the quotes
     * keep it, said in the app's language), the amounts [hidden] and the [sources] the prices came from (given to the
     * priced coins in turn; none when empty). [line] is what the status line says in Russian.
     */
    @Suppress("LongParameterList") // each is a part of the quotes' state that a scene sets
    private class Scene(
        val name: String,
        val line: String,
        val time: Long = 0,
        val busy: Boolean = false,
        val error: UiText? = null,
        val hidden: Boolean = false,
        val sources: List<PriceSource> = emptyList(),
    )

    @Before fun utc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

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
        // The refresh the activity starts is stopped and no other starts by itself: the scene sets the quotes.
        quotes().detach()
        quotes().auto = false
        // The charts are calculated anew each hour: with their clock held, a new hour does not recalculate them.
        val now = System.currentTimeMillis()
        fixture.set("chartClock", LongSupplier { now })
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
        TimeZone.setDefault(zone)
    }

    private fun quotes() = fixture.invoke("quotesModel") as QuotesViewModel

    /** Puts the quotes in [scene]'s state, as a refresh leaves them. */
    @Suppress("UNCHECKED_CAST")
    private fun hold(scene: Scene) {
        val model = quotes()
        val field = QuotesViewModel::class.java.getDeclaredField("mutable").apply { isAccessible = true }
        val state = field.get(model) as MutableStateFlow<QuoteState>
        val sources = if (scene.sources.isEmpty()) emptyMap() else
            state.value.prices.keys.withIndex().associate { (i, id) -> id to scene.sources[i % scene.sources.size] }
        state.value = state.value.copy(time = scene.time, busy = scene.busy, error = scene.error, sources = sources)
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
     * The view that shows [text]: a text view, or the Compose view that draws it (alone, or with more: the history
     * panel).
     */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The history page with the quotes of [scene], drawn once its chart is calculated. */
    private fun draw(scene: Scene) {
        for ((name, value) in CLEAR) fixture.set(name, value)
        fixture.set("balancesHidden", scene.hidden)
        hold(scene)
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", "history")
        fixture.invoke("render")
        settle()
        // The chart is calculated off the main thread, then the page is drawn again with it. The time of the prices
        // is part of the chart: a scene with another time has it calculated anew while the page keeps the previous
        // one, without «Подготавливаем историю…», so the calculation itself is waited for.
        waitFor { fixture.get("pendingChart") == null }
        waitFor { holding(fixture.activity.window.decorView, shownText(PREPARING)) == null }
        settle()
    }

    /** Draws [scene] and returns its status line with the button under it, as the screen shows them. */
    private fun show(scene: Scene, english: Boolean): Bitmap {
        draw(scene)
        val status = (fixture.invoke("quoteControls") as QuoteControls).status()
        if (!english) assertEquals("${scene.name}: the status line", scene.line, status)
        val line = status
        val shown = shownPanel(fixture, line)
        assertTrue("${scene.name}: «$line» in the history panel", shown != null)
        shown!!
        // The line and its button end the panel: from the top of the line (nothing above its text) to the button's
        // bottom (the space under a button is not its).
        val panelTop = shown.bounds.top
        val top = shown.texts().first { it.value == line }.bounds.top - panelTop
        val height = shown.controlsOf(shown.panel.after.last()).last().bottom - panelTop - top
        shown.show(shown.rows(top, height))
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val rows = shown.rows(top, height)
        assertTrue("${scene.name}: the line is on screen", rows.top >= 0 && rows.bottom <= screen.height)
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
    private fun compare(name: String, scene: Scene, english: Boolean, out: File?): String? {
        val drawn = show(scene, english)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("PriceStatusLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStatusIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, english, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to prices/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-stale.png`. */
        const val FOLDER = "prices"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        /** The prices are as of 1 January 2026, 12:00 UTC. */
        const val TIME = 1_767_268_800_000L

        /** The history page as the fixture leaves it, on one month, its download done and online. */
        val CLEAR = mapOf<String, Any?>(
            "purchasesLoaded" to true,
            "historicalHorizon" to "1m",
            "portfolioChart" to ChartType.VALUE,
            "profitPercent" to false,
            "historyStatus" to AutomaticHistory.Status.DONE,
            "historyRetryAt" to 0L,
            "historyOffline" to false,
            "historyPages" to 0,
            "historyDownload" to null,
        )

        const val PREPARING = "Подготавливаем историю…"

        const val NO_FRESH = "Нет свежих котировок"

        /** The quotes' error after a refresh that priced nothing. */
        val NO_FRESH_ERROR = UiText.Resource(R.string.no_fresh_quotes)

        /** The quotes' error after a refresh that priced some coins but not DOGE, as QuoteControls keeps it. */
        val MISSING_ERROR = UiText.Resource(R.string.no_quotes_for_coin, listOf("DOGE"))

        /** What the status line says of [MISSING_ERROR] in Russian. */
        const val MISSING = "Нет котировок: DOGE. Ни CoinGecko, ни Coinbase, ни Binance, ни OKX сейчас не дают " +
            "цену этой монеты (делистинг, неверный ID CoinGecko или сбой источника). Пока цены нет, монета не " +
            "входит в стоимость портфеля."

        val SCENES = listOf(
            Scene("none", "Цены не загружены"),
            Scene("busy", "Обновляем цены…", time = TIME, busy = true),
            Scene("stale", "Цены устарели · 01.01\u00A012:00", time = TIME),
            Scene("failed", NO_FRESH, error = NO_FRESH_ERROR),
            Scene("failed priced", "$NO_FRESH · Цены: 01.01\u00A012:00", time = TIME, error = NO_FRESH_ERROR),
            Scene("missing", "$MISSING · Цены: 01.01\u00A012:00", time = TIME, error = MISSING_ERROR),
            Scene(
                "hidden",
                "Не удалось обновить цены. · Цены: 01.01\u00A012:00",
                time = TIME,
                error = MISSING_ERROR,
                hidden = true,
            ),
            Scene("one source", "Цены устарели · 01.01\u00A012:00 · CoinGecko", time = TIME,
                sources = listOf(PriceSource.COINGECKO)),
            // Said in the order the sources are asked in, whatever coins they priced.
            Scene("three sources", "Цены устарели · 01.01\u00A012:00 · CoinGecko, Binance, OKX", time = TIME,
                sources = listOf(PriceSource.OKX, PriceSource.COINGECKO, PriceSource.BINANCE)),
            Scene("four sources", "Цены устарели · 01.01\u00A012:00 · CoinGecko, Coinbase, Binance, OKX", time = TIME,
                sources = listOf(PriceSource.BINANCE, PriceSource.OKX, PriceSource.COINBASE, PriceSource.COINGECKO)),
        )
    }
}
