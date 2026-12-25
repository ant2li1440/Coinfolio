package com.coinfolio.portfolio

import android.content.SharedPreferences
import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.data.BinanceHistoryClient
import com.coinfolio.portfolio.data.HistoryRateLimit
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.BooleanSupplier
import java.util.function.LongSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The download of past prices: one that hangs is given up a fixed time after it started, so the next request can
 * run; a history too long for one session is loaded by the sessions that follow it, with nobody pressing
 * «Повторить загрузку»; and a provider's limit is tried again once it has passed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryDownloadsTest {
    private val controller: ActivityController<ComponentActivity> =
        Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val prefs: SharedPreferences = activity.getSharedPreferences("history-downloads-test", 0)
    private var renders = 0
    private var purchases = listOf(Portfolio.Purchase("p1", "bitcoin", 0.5, 60000.0, "2025-10-01", 30000.0))
    private val chartPanel = ChartPanel(activity, kit, motion, object : ChartPanel.Host {
        override fun amountsHidden() = false
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun symbol(coin: String) = "BTC"
        override fun render() = Unit
        override fun show(dialog: android.app.Dialog) = Unit
    })
    private val history = HistoryCharts(activity, kit, object : HistoryCharts.Host {
        override fun foreground() = true
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun session() = BooleanSupplier { true }
        override fun backups(): LocalBackups? = null
        override fun uid() = "history-downloads-test"
        override fun purchases() = purchases
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun quotes() = mapOf("bitcoin" to 68400.0)
        override fun quoteTime() = 1_770_000_000_000L
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun chart() = chartPanel
        override fun preferences() = prefs
        override fun render() { renders++ }
        override fun requestRender() { renders++ }
        override fun toast(message: String) = Unit
    })
    private val downloads = history.downloads()

    /** Holds every page request until the test ends: the provider never answers. */
    private val answer = CountDownLatch(1)
    private val asked = CountDownLatch(1)

    @After fun release() {
        answer.countDown()
        if (!activity.isDestroyed) controller.pause().stop().destroy()
    }

    private fun field(name: String): Any? =
        HistoryDownloads::class.java.getDeclaredField(name).apply { isAccessible = true }.get(downloads)

    private fun hang() {
        HistoryDownloads::class.java.getDeclaredField("historyGatewayOverride").apply { isAccessible = true }
            .set(downloads, AutomaticHistory.Gateway { _ ->
                asked.countDown()
                try {
                    answer.await()
                } catch (stopped: InterruptedException) {
                    throw IOException("cancelled", stopped)
                }
                emptyMap()
            })
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Every page asked for is answered by [provider], at once: the test does not wait between requests. */
    private fun answer(provider: (AutomaticHistory.Page) -> Map<Long, Double>) {
        HistoryDownloads::class.java.getDeclaredField("historyGatewayOverride").apply { isAccessible = true }
            .set(downloads, object : AutomaticHistory.Gateway {
                override fun fetch(page: AutomaticHistory.Page) = provider(page)
                override fun spacing(source: Int) = 0L
            })
    }

    /** A price for each day or hour of [page]. */
    private fun prices(page: AutomaticHistory.Page): Map<Long, Double> =
        (page.from..page.through step page.step).associateWith { 20.0 }

    /** The charts' clock stands at [NOW], so a provider's limit ends when the test says. */
    private fun fixClock() {
        HistoryCharts::class.java.getDeclaredField("chartClock").apply { isAccessible = true }
            .set(history, LongSupplier { NOW })
    }

    /** Waits for the download now running to end and for what it posts to the main thread. */
    private fun finish() {
        var waited = 0
        while (field("historyDownload") != null && waited++ < WAIT_STEPS) {
            Thread.sleep(WAIT_MS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertNull("The download has ended", field("historyDownload"))
    }

    /**
     * Forty coins bought eight years ago need more pages of prices than one session asks for. The chart, drawn
     * again in the same hour as it is after every change, starts the next session by itself, and the next, until
     * the first day of every coin has been asked for: «Всё» then has the whole history to show.
     */
    @Test fun aHistoryTooLongForOneSessionIsLoadedByThoseThatFollowIt() {
        val coins = TICKERS.split(' ').mapNotNull(BinanceHistoryClient::coinOf)
        assertEquals(COINS, coins.size)
        purchases = coins.mapIndexed { i, coin -> Portfolio.Purchase("p$i", coin, 1.0, 10.0, FIRST_DAY, 10.0) }
        val earliest = ConcurrentHashMap<String, Long>()
        val pages = AtomicInteger()
        answer { page ->
            pages.incrementAndGet()
            if (!page.hourly) earliest.merge(page.coin, page.from, ::minOf)
            prices(page)
        }

        downloads.request(NOW, "k1", false)
        finish()
        assertTrue("One session does not reach the first day", pages.get() < PAGES_NEEDED)
        var sessions = 1
        // The chart is drawn again, in the same hour: the same key.
        while (field("downloadedHistoryKey") == null && sessions < SESSIONS_AT_MOST) {
            downloads.request(NOW, "k1", false)
            finish()
            sessions++
        }

        assertEquals(AutomaticHistory.Status.DONE, field("historyStatus"))
        assertTrue("More than one session was needed: $sessions", sessions > 1)
        val first = LocalDate.parse(FIRST_DAY).toEpochDay() * DAY_SECONDS
        assertEquals("Every coin was asked for from its first day", coins.associateWith { first }, earliest.toMap())
        // Nothing is left to ask for: another drawing starts no download.
        val asked = pages.get()
        downloads.request(NOW, "k1", false)
        assertNull(field("historyDownload"))
        assertEquals(asked, pages.get())
    }

    /**
     * A provider that answers «too many requests» is left alone until the time it names. Once that has passed
     * the download is asked for again by itself, as «Следующая попытка после …» says, with no press of the
     * button and no wait for the next hour.
     */
    @Test fun aProvidersLimitIsTriedAgainOnceItHasPassed() {
        fixClock()
        val limited = AtomicInteger()
        answer { page ->
            if (page.source == AutomaticHistory.BINANCE && limited.getAndIncrement() == 0) {
                throw HistoryRateLimit(NOW + LIMIT_MS)
            }
            prices(page)
        }
        downloads.request(NOW, "k1", false)
        finish()
        assertEquals(AutomaticHistory.Status.LIMIT, field("historyStatus"))
        assertEquals("k1", field("downloadedHistoryKey"))

        pass(LIMIT_MS - 1)
        assertEquals("Not before the limit has passed", "k1", field("downloadedHistoryKey"))
        pass(2 * SLACK_MS)
        assertNull("The next drawing asks again", field("downloadedHistoryKey"))
        downloads.request(NOW + LIMIT_MS + SLACK_MS, "k1", false)
        finish()
        assertEquals(AutomaticHistory.Status.DONE, field("historyStatus"))
    }

    /**
     * The chart of a coin the portfolio has no records of asks for that coin's prices too, from three years back,
     * and keeps them next to those of the coins bought and of the coins the portfolio is compared with (COMPARED);
     * another chart asks for those alone, and the prices of the coin without records are not kept with theirs.
     */
    @Test fun theCoinWithoutRecordsOnScreenIsDownloadedFromThreeYearsBack() {
        fixClock()
        val earliest = ConcurrentHashMap<String, Long>()
        answer { page ->
            if (!page.hourly) earliest.merge(page.coin, page.from, ::minOf)
            prices(page)
        }
        history.beforeRender()
        history.panel(WATCHED, null, emptyList())
        history.afterRender()
        finish()

        val today = LocalDate.ofEpochDay(NOW / 1000 / DAY_SECONDS)
        val first = today.minusYears(3)
        assertEquals(first.toEpochDay() * DAY_SECONDS, HistoryDownloads.watchStart(NOW))
        val bought = LocalDate.parse("2025-10-01").toEpochDay() * DAY_SECONDS
        val watched = first.toEpochDay() * DAY_SECONDS
        assertEquals(mapOf("bitcoin" to bought, "ethereum" to bought, WATCHED to watched), earliest.toMap())
        assertEquals(COMPARED + WATCHED, downloads.daily().keys)
        assertEquals(first.toString(), downloads.daily().getValue(WATCHED).keys.min())
        assertEquals("2025-10-01", downloads.daily().getValue("bitcoin").keys.min())

        // The portfolio's chart: only the coin bought and the coins compared with are asked for and kept.
        history.beforeRender()
        history.panel(null, null, emptyList())
        history.afterRender()
        finish()
        assertEquals(COMPARED, downloads.daily().keys)

        // A coin with records is asked for from its first record, whatever chart is on screen.
        history.beforeRender()
        history.panel("bitcoin", null, emptyList())
        history.afterRender()
        finish()
        assertEquals(COMPARED, downloads.daily().keys)

        // Back on the chart of the coin without records, in the same hour: its prices are there again.
        history.beforeRender()
        history.panel(WATCHED, null, emptyList())
        history.afterRender()
        finish()
        assertEquals(COMPARED + WATCHED, downloads.daily().keys)
    }

    /**
     * Bitcoin and Ethereum, which «Аналитика» compares the portfolio with, are asked for from the day of the first
     * record, whichever coin that record is of: Solana bought on 1 September and Bitcoin on 1 October ask for all
     * three from 1 September.
     */
    @Test fun theCoinsThePortfolioIsComparedWithAreDownloadedFromTheFirstRecord() {
        fixClock()
        purchases = purchases + Portfolio.Purchase("p2", "solana", 10.0, 200.0, "2025-09-01", 2000.0)
        val earliest = ConcurrentHashMap<String, Long>()
        answer { page ->
            if (!page.hourly) earliest.merge(page.coin, page.from, ::minOf)
            prices(page)
        }
        history.beforeRender()
        history.panel(null, null, emptyList())
        history.afterRender()
        finish()

        val first = LocalDate.parse("2025-09-01").toEpochDay() * DAY_SECONDS
        assertEquals(mapOf("bitcoin" to first, "ethereum" to first, "solana" to first), earliest.toMap())
        assertEquals("2025-09-01", downloads.daily().getValue("ethereum").keys.min())
        assertEquals("2025-09-01", downloads.daily().getValue("bitcoin").keys.min())
    }

    /** Which sessions are followed by another: those cut short that kept something, and not without end. */
    @Test fun aSessionIsFollowedOnlyWhenItWasCutShortAndKeptSomething() {
        fun outcome(deferred: Boolean, saved: Int) = AutomaticHistory.Outcome().apply {
            hasDeferredRequests = deferred
            this.saved = saved
            processed = maxOf(saved, 1)
        }
        assertTrue(HistoryDownloads.follows(outcome(deferred = true, saved = 1), 0))
        assertFalse("It asked for everything", HistoryDownloads.follows(outcome(deferred = false, saved = 300), 0))
        assertFalse("It kept nothing", HistoryDownloads.follows(outcome(deferred = true, saved = 0), 0))
        assertTrue(HistoryDownloads.follows(outcome(deferred = true, saved = 1), HistoryDownloads.MAX_FOLLOWING - 1))
        assertFalse("Not without end", HistoryDownloads.follows(outcome(true, 1), HistoryDownloads.MAX_FOLLOWING))
    }

    @Test fun aDownloadThatHangsIsGivenUpAtItsDeadline() {
        hang()
        downloads.request(1_770_000_000_000L, "k1", false)
        assertTrue("The provider was asked", asked.await(10, TimeUnit.SECONDS))
        pass(DEADLINE - 1)
        assertNotNull("Still waiting just before the deadline", field("historyDownload"))
        assertNull(field("downloadedHistoryKey"))
        pass(1)
        assertNull(field("historyDownload"))
        assertEquals("k1", field("downloadedHistoryKey"))
        assertEquals(AutomaticHistory.Status.CONTINUE, field("historyStatus"))
    }

    private companion object {
        /** HistoryDownloads gives a download its session limit and 22 seconds more. */
        const val DEADLINE = AutomaticHistory.MAX_SESSION_MILLIS + 22_000

        const val NOW = 1_770_000_000_000L
        const val DAY_SECONDS = 86_400L

        /** A coin the portfolio has no purchase and no operation of. */
        const val WATCHED = "binancecoin"

        /** The coin bought, and the coins the portfolio is compared with (Benchmarks): what every chart asks for. */
        val COMPARED = setOf("bitcoin", "ethereum")
        const val COINS = 40

        /** Forty coins whose past prices Binance has. */
        const val TICKERS = "BTC ETH SOL BNB XRP DOGE ADA TRX AVAX LINK DOT SUI LTC SHIB UNI NEAR APT XLM ATOM ALGO " +
            "HBAR ETC FIL ICP OP ARB AAVE PEPE SEI INJ BCH POL RENDER GRT THETA XTZ IOTA GALA FLOW 1INCH"
        const val FIRST_DAY = "2018-01-01"

        /** A session asks for 320 pages at most; these coins need more than that from Binance alone. */
        const val PAGES_NEEDED = 400
        const val SESSIONS_AT_MOST = 10

        const val LIMIT_MS = 80_000L
        const val SLACK_MS = 1_000L

        const val WAIT_MS = 20L
        const val WAIT_STEPS = 3_000
    }
}
