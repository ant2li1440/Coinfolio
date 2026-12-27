package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.data.ExchangeDayPrices
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/**
 * The value charts and the months count what the pages count: the purchases and sales that the exchanges'
 * histories come to, with the records written down by hand. Here nothing is written down, and a Bybit counted in
 * the portfolio was first seen in March holding half a bitcoin, two ether and 1 000 USDT.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeRecordsChartsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val activity: MainActivity get() = controller.get()
    private val bybit = Exchanges.BYBIT

    /** The coins whose past prices were asked of the providers. */
    private val asked: MutableSet<String> = Collections.synchronizedSet(HashSet())

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val nowhere = ExchangeDayPrices.Finder { DayPrices { _, _ -> null } }
        AppContainer.of(app).replaceHeldRecords(HeldRecordsRepository(app, nowhere, Dispatchers.Unconfined))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        activity.records.purchases.clear()
        activity.records.balanceOperations.clear()
        activity.records.forgetFigures()
        activity.held.start()
        // No provider has a price of any past day, and each says which coin it was asked for.
        val downloads = activity.services.history().downloads()
        HistoryDownloads::class.java.getDeclaredField("historyGatewayOverride").apply { isAccessible = true }
            .set(downloads, object : AutomaticHistory.Gateway {
                override fun fetch(page: AutomaticHistory.Page): Map<Long, Double> {
                    asked += page.coin
                    return emptyMap()
                }
                override fun spacing(source: Int) = 0L
            })
    }

    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        for (exchange in Exchanges.ALL) Exchanges.disconnect(app, exchange)
        File(app.filesDir, "exchange-history/day-prices.json").delete()
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Runs the main thread until [done], for at most five seconds: the charts are worked out off it. */
    private fun waitUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(PAUSE_MS)
        }
        settle()
    }

    private fun show(section: String) {
        fixture.set("selectedSection", section)
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        settle()
    }

    private fun at(day: String) =
        LocalDate.parse(day).atTime(NOON, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun bybitHolds(time: Long, vararg held: String) {
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(bybit, "fixture").commit()
        if (!Exchanges.hasBook(app, bybit)) Exchanges.setBook(app, bybit, null)
        Exchanges.keep(app, Exchanges.Snapshot(bybit, time, held.map {
            val words = it.split(' ')
            Exchanges.Balance(words[0], words[1].toDouble(), words.getOrNull(3)?.toDouble())
        }))
    }

    /** First seen in March, and read again a minute ago with nothing changed but the prices it tells. */
    private fun theOwnersBybit() {
        bybitHolds(at(FIRST_SEEN), "BTC 0.5 at 60000", "ETH 2 at 3000", "USDT 1000 at 1")
        bybitHolds(System.currentTimeMillis() - MINUTE, "BTC 0.5 at 68000", "ETH 2 at 3100", "USDT 1000 at 1")
        settle()
    }

    /** The portfolio's chart of all its time, once worked out. */
    private fun chart(): PerformanceSeries.Frame? = activity.services.history().portfolioAllTime()

    /** The chart of all the time of [coin], once worked out. */
    private fun chartOf(coin: String): PerformanceSeries.Frame? {
        val charts = HistoryCharts::class.java.getDeclaredField("readyCharts").apply { isAccessible = true }
            .get(activity.services.history()) as Map<*, *>
        val ready = charts["asset/$coin"] ?: return null
        val frames = ready.javaClass.getDeclaredField("frames").apply { isAccessible = true }.get(ready) as Map<*, *>
        return frames[PerformanceSeries.H_ALL] as PerformanceSeries.Frame?
    }

    @Test fun theChartCountsWhatTheExchangesHistoryComesTo() {
        theOwnersBybit()

        show("analytics")
        waitUntil { chart()?.points?.isNotEmpty() == true }

        val last = chart()!!.points.last()
        assertEquals("What was paid, by the prices of the day Bybit was first seen", INVESTED, last.invested, CENT)
        assertEquals("Worth now: the app's prices, and Bybit's for USDT, which the app has none of", VALUE,
            last.value!!, CENT)
        val first = LocalDate.parse(FIRST_SEEN).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        assertTrue("It begins when the coins came", chart()!!.points.first().at >= first)
    }

    @Test fun theMonthsAddUpToItsResult() {
        theOwnersBybit()
        show("analytics")
        waitUntil { activity.services.history().months().isNotEmpty() }

        val months = activity.services.history().months()

        assertEquals(VALUE - INVESTED, months.sumOf { it.profit }, CENT)
    }

    /** Read while «Аналитика» is on screen: the chart is worked out again with what the exchange added. */
    @Test fun anExchangeReadWhileTheChartIsShownIsCountedInIt() {
        show("analytics")
        settle()

        theOwnersBybit()
        waitUntil { chart()?.points?.lastOrNull()?.invested == INVESTED }

        assertEquals(INVESTED, chart()!!.points.last().invested, CENT)
    }

    @Test fun whatIsWrittenDownByHandIsChartedWithIt() {
        theOwnersBybit()
        activity.records.purchases += Portfolio.Purchase("own", "bitcoin", 0.25, 40_000.0, "2026-02-01", 10_000.0)
        activity.events.onLedgerSnapshot(true, true)
        settle()

        show("analytics")
        waitUntil { chart()?.points?.lastOrNull()?.invested == INVESTED + 10_000.0 }

        val last = chart()!!.points.last()
        assertEquals(INVESTED + 10_000.0, last.invested, CENT)
        assertEquals(VALUE + 0.25 * BITCOIN, last.value!!, CENT)
    }

    /** One of the two ether is gone a minute ago: a sale by the app's estimate, and the chart counts it. */
    @Test fun coinsThatLeftTheExchangeAreChartedAsSold() {
        bybitHolds(at(FIRST_SEEN), "BTC 0.5 at 60000", "ETH 2 at 3000", "USDT 1000 at 1")
        bybitHolds(System.currentTimeMillis() - MINUTE, "BTC 0.5 at 68000", "ETH 1 at 3100", "USDT 1000 at 1")
        settle()
        assertEquals(listOf("ethereum"), activity.records.countedOperations().map { it.coin })

        show("analytics")
        waitUntil { chart()?.points?.lastOrNull()?.invested == INVESTED - ETHER_PAID }

        val last = chart()!!.points.last()
        assertEquals("What was paid for the ether that is left", INVESTED - ETHER_PAID, last.invested, CENT)
        assertEquals(VALUE - ETHER, last.value!!, CENT)
        assertEquals("Sold at the price Bybit told that day", 3_100.0 - ETHER_PAID, last.realized, CENT)
    }

    /** A coin the records account for has a chart of its value and what was paid, not of its price alone. */
    @Test fun aCoinOfTheExchangesIsChartedFromItsRecords() {
        theOwnersBybit()
        show("portfolio")
        val row = UiNodes.all(fixture.get("pageView") as View)
            .first { it.description.startsWith("Позиция ") && it.description.contains("BTC") }
        assertTrue(row.click())
        settle()
        waitUntil { chartOf("bitcoin")?.points?.isNotEmpty() == true }

        val frame = chartOf("bitcoin")
        assertNotNull(frame)
        assertFalse("Not a chart of the price alone", frame!!.prices)
        assertEquals(0.5 * 60_000, frame.points.last().invested, CENT)
        assertEquals(0.5 * BITCOIN, frame.points.last().value!!, CENT)
    }

    @Test fun thePastPricesOfItsCoinsAreAskedFor() {
        theOwnersBybit()

        show("analytics")
        waitUntil { asked.containsAll(listOf("bitcoin", "ethereum")) }

        assertTrue(asked.toString(), asked.containsAll(listOf("bitcoin", "ethereum")))
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SETTLE_STEPS = 4
        const val STEP_MS = 250L
        const val WAIT_MS = 5_000L
        const val PAUSE_MS = 5L
        const val MINUTE = 60_000L
        const val NOON = 12
        const val CENT = 0.005
        const val FIRST_SEEN = "2026-03-05"

        /** The fixture's price of a bitcoin. */
        const val BITCOIN = 68_400.0

        /** The fixture's price of an ether, and what one was paid for when Bybit was first seen. */
        const val ETHER = 3_140.0
        const val ETHER_PAID = 3_000.0

        /** Half a bitcoin at 60 000, two ether at 3 000 and 1 000 USDT at a dollar. */
        const val INVESTED = 37_000.0

        /** Half a bitcoin at 68 400 and two ether at 3 140, as the app prices them; 1 000 USDT at Bybit's dollar. */
        const val VALUE = 41_480.0
    }
}
