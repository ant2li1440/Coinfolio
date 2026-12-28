package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.AbstractComposeView
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import com.coinfolio.portfolio.ui.quotes.QuotesViewModel
import com.google.firebase.FirebaseApp
import java.time.Duration
import java.time.LocalDate
import java.util.Random
import java.util.TimeZone
import java.util.function.LongSupplier
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * The real MainActivity signed in with ScreensVisualTest's portfolio, as the history panel's tests
 * (HistoryPanelLookTest, HistoryChartMotionTest) show it: every price, the time of the prices and the chart's clock
 * are fixed (1 July 2026, on a clock in UTC), and the coins' daily prices are a walk that is the same on every run,
 * so the panel does not depend on today. [frame] runs a frame of Compose (the test's clock) while it waits.
 */
internal class HistoryScreen(private val frame: () -> Unit = {}) {
    private var controller: ActivityController<MainActivity>? = null
    val fixture = ScreensVisualTest()
    private val zone: TimeZone = TimeZone.getDefault()

    /** The tab «Аналитика» is opened on (AnalyticsTabs): the history panel's, until a test asks for another. */
    var tab = AnalyticsTabs.DYNAMICS

    /** How the charts are calculated in this activity, so a page that holds the calculation can give it back. */
    private lateinit var calculation: Any

    /**
     * Where a panel is: the «История» page (a coin's, or the portfolio's), a coin's page or «Аналитика»; or the home
     * page, which has none.
     */
    enum class Page { HISTORY, COIN, ANALYTICS, HOME }

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio at fixed prices. */
    fun start(theme: String, english: Boolean) = start(theme, if (english) Language.EN else Language.RU)

    /** The same in [language]. */
    fun start(theme: String, language: Language) {
        controller?.pause()?.stop()?.destroy()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(language)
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
        // A coin's history page is shown only for a coin with a history on the device: it is read before a page.
        recorder().forAsset(COIN)
        diskRead()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    fun stop() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        AppLanguage.use(false)
        TimeZone.setDefault(zone)
    }

    fun quotes() = fixture.invoke("quotesModel") as QuotesViewModel

    private fun recorder() = fixture.invoke("recorder") as BalanceRecorder

    /** The history charts of the activity: the period and the days they show. */
    internal fun charts() = fixture.invoke("history") as HistoryCharts

    /**
     * The daily prices of the fixture's coins from 1 October 2025 to the day before [NOW], a walk from where each
     * was bought to its price now: the same on every run and every day.
     */
    private fun daily(): Map<String, Map<String, Double>> {
        val random = Random(SEED)
        val walks = WALKS.mapValues { (coin, start) -> walk(random, start, QUOTES.getValue(coin)) }
        // The coin without records walks after the others, so their walks are what they were before it had one.
        return walks + (WATCHED to walk(random, WATCHED_START, WATCHED_PRICE))
    }

    /** A walk of daily prices from [start] on [FIRST_DAY] to the day before [TODAY], ending at [last]. */
    private fun walk(random: Random, start: Double, last: Double): Map<String, Double> {
        val end = LocalDate.parse(TODAY)
        val series = LinkedHashMap<String, Double>()
        var price = start
        var day = LocalDate.parse(FIRST_DAY)
        while (day.isBefore(end)) {
            price *= 1 + random.nextGaussian() * STEP + DRIFT
            series[day.toString()] = price
            day = day.plusDays(1)
        }
        // The walk ends at the price now, so the last day joins the line's live end.
        val scale = last / price
        return series.mapValues { it.value * scale }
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
     * is drawn again a moment after the calculation answers (so the main thread's clock moves on too). The page's
     * Compose view stays and shows the page drawn again in a frame to come: each step runs a [frame] of Compose too.
     */
    fun waitFor(ready: () -> Boolean) {
        var waited = 0
        while (!ready() && waited++ < WAIT_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WAIT_MS))
            frame()
            Thread.sleep(WAIT_MS)
        }
        assertTrue("Ready in time", ready())
    }

    /**
     * The view that shows [text]: a text view, or the Compose view that draws it (alone, or with more: the history
     * panel).
     */
    fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /**
     * Shows [page] with the history of [coin] (null: the portfolio's), with what is [set] over [CLEAR], once its
     * chart is calculated, or while it is, with the calculation [held] so it never answers. [settle] runs what is
     * due after the page is drawn.
     */
    fun open(page: Page, coin: String?, set: Map<String, Any?>, held: Boolean, settle: () -> Unit) {
        for ((name, value) in CLEAR + set) fixture.set(name, value)
        fixture.set("reconstructionWork", if (held) SerialWork(StandardTestDispatcher()) else calculation)
        fixture.set("calculatedAnalytics", null)
        charts().invalidate()
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", if (page == Page.HISTORY) coin else null)
        when (page) {
            Page.HISTORY -> {
                fixture.set("selectedSection", "history")
                fixture.invoke("render")
            }
            Page.ANALYTICS -> {
                ViewModelProvider(fixture.activity)[AnalyticsViewModel::class.java].tab = tab
                fixture.set("selectedSection", "analytics")
                fixture.invoke("render")
            }
            Page.COIN -> {
                fixture.set("selectedSection", "portfolio")
                fixture.invoke("openAsset", arrayOf(String::class.java), coin)
            }
            Page.HOME -> {
                fixture.set("selectedSection", "portfolio")
                fixture.invoke("render")
            }
        }
        settle()
        if (!held) {
            // The chart is calculated off the main thread, then the page is drawn again with it. A tab of «Аналитика»
            // without the panel says nothing of the wait: the calculation is asked whether it has answered.
            waitFor { holding(fixture.activity.window.decorView, shownText(PREPARING)) == null }
            waitFor { fixture.get("pendingChart") == null }
            settle()
        }
    }

    /**
     * Opens [page] as [open] does, once for each of its tabs («Аналитика» has four; another page is one), and after
     * each runs [each] with what tells the tab in a name: nothing for a page without tabs.
     */
    fun openEachTab(page: Page, coin: String?, settle: () -> Unit, each: (String) -> Unit) {
        if (page != Page.ANALYTICS) {
            open(page, coin, emptyMap(), false, settle)
            each("")
            return
        }
        val first = tab
        for (index in AnalyticsTabs.TITLES.indices) {
            tab = index
            open(page, coin, emptyMap(), false, settle)
            each("-tab$index")
        }
        tab = first
    }

    companion object {
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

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

        /**
         * A coin the fixture's portfolio has no records of and no price of its own: the fixture's Binance holds
         * 1.2 BNB at 612.5. Where its daily walk starts, and the price it ends at, the exchange's.
         */
        const val WATCHED = "binancecoin"
        const val WATCHED_START = 540.0
        const val WATCHED_PRICE = 612.5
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
            "historicalWindow" to 0,
            "historicalBack" to 0,
            "portfolioChart" to ChartType.VALUE,
            "coinChart" to ChartType.PRICE,
            "profitPercent" to false,
            "historyStatus" to AutomaticHistory.Status.DONE,
            "historyRetryAt" to 0L,
            "historyOffline" to false,
            "historyPages" to 0,
            "historyDownload" to null,
        )
    }
}
