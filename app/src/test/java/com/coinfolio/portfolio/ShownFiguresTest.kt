package com.coinfolio.portfolio

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.UiText
import com.coinfolio.portfolio.ui.asset.AssetTab
import com.google.firebase.FirebaseApp
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
 * In a display currency other than the dollar the pages count each record at the rate of its day (DisplayLedger),
 * with the rates of past days brought in the background (FxHistory), and the daily summary says the result so too;
 * what is stored stays in dollars. The fixture's portfolio (ScreensVisualTest), 0.93 euro for a dollar today and
 * 0.8 on every past day: what was put in reads 0.8 / 0.93 of what it reads at today's rate.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class ShownFiguresTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private lateinit var a: MainActivity
    private lateinit var currencyBefore: String
    private lateinit var ratesBefore: Map<String, Double>

    /** How many times the rates were asked for. */
    private val asked = AtomicInteger()

    @Before fun start() {
        currencyBefore = Formats.currency
        ratesBefore = Formats.rates
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        a = fixture.activity
        fixture.seed()
        val source = FxHistory.Source { _, from, to ->
            asked.incrementAndGet()
            generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.associateWith { PAST }
        }
        AppContainer.of(a).replaceFxHistory(FxHistory(File(a.cacheDir, "fx-shown"), source))
        show("portfolio")
    }

    @After fun stop() {
        controller.pause().stop().destroy()
        Formats.currency = currencyBefore
        Formats.rates = ratesBefore
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun show(section: String) {
        a.nav.selectedSection = section
        a.nav.selectedCoinId = null
        a.render()
        idle()
    }

    /** Runs the main thread until [done], for at most five seconds. */
    private fun waitUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        idle()
    }

    /** Whether the pages count what was put in at the past days' rate. */
    private fun atPastRates(): Boolean =
        abs(a.records.shownSnapshot().invested - a.records.analyticsSnapshot().invested * PAST / NOW) < 1e-6

    private fun inEuros() {
        a.currency.setDisplayCurrency("EUR")
        waitUntil(::atPastRates)
        assertTrue("the rates of past days came", atPastRates())
    }

    private fun texts(): List<String> = UiNodes.texts(a.window.decorView).map { it.value }

    /** The portfolio's all-time chart as last counted; null before it is. */
    private fun chart() = a.services.history().portfolioAllTime()

    private fun near(expected: Double, actual: Double) = abs(expected - actual) <= 1e-9 * maxOf(1.0, abs(expected))

    private fun near(expected: Double?, actual: Double?) =
        if (expected == null || actual == null) expected == actual else near(expected, actual)

    /** [euros] reads [dollars] counted at the past days' rate: what it was worth, put in and realised. */
    private fun atPastRates(dollars: PerformanceSeries.Point, euros: PerformanceSeries.Point) =
        near(dollars.value?.times(PAST / NOW), euros.value) && near(dollars.invested * PAST / NOW, euros.invested) &&
            near(dollars.realized * PAST / NOW, euros.realized)

    /** Every past day of [euros] reads that of [dollars] counted at the past days' rate. */
    private fun atPastRates(dollars: List<PerformanceSeries.Point>, euros: List<PerformanceSeries.Point>) =
        dollars.size == euros.size && dollars.zip(euros).dropLast(1).all { (usd, eur) -> atPastRates(usd, eur) }

    /** The note under the figures when [count] records are counted at today's rate of [code]. */
    private fun note(count: Int, code: String) =
        "Записей по сегодняшнему курсу $code: $count — курс на их день неизвестен."

    /** The Host a part was built with. */
    @Suppress("UNCHECKED_CAST")
    private fun <T> host(part: Any): T =
        part.javaClass.getDeclaredField("host").apply { isAccessible = true }.get(part) as T

    @Test fun inEurosEachRecordCountsAtTheRateOfItsDay() {
        val dollars = a.records.analyticsSnapshot()
        inEuros()
        val shown = a.records.shownSnapshot()
        assertEquals(dollars.invested * PAST / NOW, shown.invested, 1e-6)
        assertEquals("stored in dollars", dollars.invested, a.records.analyticsSnapshot().invested, 1e-9)
        assertEquals("worth the same now", dollars.totalValue!!, shown.totalValue!!, 1e-9)
        assertEquals("asked once", 1, asked.get())
    }

    @Test fun thePageOnScreenIsDrawnAgainWhenTheRatesCome() {
        // Drawn at today's rate as the currency is chosen; then again as the rates of past days come.
        inEuros()
        val invested = Formats.money(a.records.shownSnapshot().invested)
        val texts = UiNodes.texts(a.window.decorView).map { it.value }
        assertTrue("$invested in $texts", texts.any { it.contains(invested) })
    }

    @Test fun thePagesReadTheShownFigures() {
        inEuros()
        val shown = a.records.shownSnapshot()
        val top: HomeSummary.Host = host(a.pages.homeSummary())
        assertSame(shown, top.snapshot())
        assertNotSame(a.records.analyticsSnapshot(), top.snapshot())
        assertSame(shown, host<PortfolioRows.Host>(a.pages.portfolioRows()).snapshot())
        assertSame(shown, host<OtherAssetsScreen.Host>(a.pages.others()).snapshot())
        assertSame(shown, host<AnalyticsPage.Host>(a.pages.analyticsPage()).snapshot())
        val coin: CoinPage.Host = host(a.pages.coinPage())
        assertSame(a.records.shownHolding("bitcoin"), coin.holding("bitcoin"))
        assertEquals(a.records.holding("bitcoin")!!.cost * PAST / NOW, coin.holding("bitcoin")!!.cost, 1e-6)
    }

    @Test fun theAnalysisSaysWhatWasPutInAtTheRatesOfItsDays() {
        inEuros()
        show("insights")
        val put = "Вложено " + Formats.money(a.records.shownSnapshot().invested)
        val texts = UiNodes.texts(a.window.decorView).map { it.value }
        assertTrue("$put in $texts", texts.any { it.contains(put) })
    }

    /** The holdings the widget and the daily summary keep, as last saved by the home page. */
    private fun summaryCoins(): List<DailySummary.Coin> {
        val prefs = a.getSharedPreferences("coinfolio_summary_v1", Context.MODE_PRIVATE)
        val coins = JSONObject(prefs.getString("snapshot", null)!!).getJSONArray("coins")
        return (0 until coins.length()).map { coins.getJSONObject(it) }.map {
            DailySummary.Coin(it.getString("id"), it.getString("symbol"), it.getDouble("quantity"),
                it.getDouble("cost"), it.getDouble("realized"), if (it.isNull("price")) null else it.getDouble("price"))
        }
    }

    /**
     * The daily summary and the widget say the value and the result the home page says, with what was realised on a
     * coin sold out whose price is not known (the fixture's dogecoin).
     */
    @Test fun theDailySummarySaysTheResultOfTheHomePageInDollars() {
        val coins = summaryCoins()
        val dogecoin = coins.first { it.id == "dogecoin" }
        assertEquals(0.0, dogecoin.quantity, 0.0)
        assertNull(dogecoin.price)
        assertEquals(1440.0 - 1020.0, dogecoin.realized, 1e-9)
        val summary = DailySummary.evaluate(coins, emptyMap())
        val home = a.records.analyticsSnapshot()
        assertEquals(home.totalValue!!, summary.value!!, 1e-6)
        assertEquals(home.totalProfit!!, summary.profit!!, 1e-6)
    }

    /**
     * In euros the daily summary says the result the home page says: what was put in and taken out at the rates of
     * their days (0.8 / 0.93 of the stored dollars, kept with today's rate saved beside them). What the coins are
     * worth is the same as in dollars.
     */
    @Test fun theDailySummarySaysTheResultOfTheHomePageInEuros() {
        val dollars = DailySummary.evaluate(summaryCoins(), emptyMap())
        inEuros()
        show("portfolio")
        val prefs = a.getSharedPreferences("coinfolio_summary_v1", Context.MODE_PRIVATE)
        val saved = JSONObject(prefs.getString("snapshot", null)!!)
        assertEquals("EUR", saved.getString("currency"))
        assertEquals(NOW, saved.getJSONObject("rates").getDouble("EUR"), 0.0)
        val coins = summaryCoins()
        val bitcoin = coins.first { it.id == "bitcoin" }
        val stored = a.records.holding("bitcoin")!!
        assertEquals(stored.cost * PAST / NOW, bitcoin.cost, 1e-6)
        assertEquals(stored.realized * PAST / NOW, bitcoin.realized, 1e-6)
        val euros = DailySummary.evaluate(coins, emptyMap())
        val shown = a.records.shownSnapshot()
        assertEquals(shown.totalProfit!!, euros.profit!!, 1e-6)
        assertEquals("worth the same", dollars.value!!, euros.value!!, 1e-9)
        assertTrue("another result than in dollars", abs(dollars.profit!! - euros.profit!!) > 1)
    }

    @Test fun anEarlierRecordBringsTheRatesOfEarlierDays() {
        inEuros()
        a.records.purchases.add(Portfolio.Purchase("e1", "bitcoin", 0.01, 20000.0, "2024-01-15"))
        a.events.onLedgerSnapshot(true, true)
        waitUntil { asked.get() == 2 && atPastRates() }
        assertEquals(2, asked.get())
        assertTrue("the new purchase at the rate of its day", atPastRates())
    }

    @Test fun aNewRateTodayCountsThePagesAgain() {
        inEuros()
        a.currency.saveFiatRates(HashMap(Formats.rates).apply { put("EUR", PAST) })
        idle()
        assertEquals("every day at the same rate", a.records.analyticsSnapshot().invested,
            a.records.shownSnapshot().invested, 1e-6)
        assertEquals("the rates of past days are recent", 1, asked.get())
    }

    @Test fun newRatesOfTodayBringThoseOfPastDaysToo() {
        // The display currency as read at the start, before any rates of past days.
        Formats.currency = "EUR"
        a.records.forgetShown()
        a.currency.saveFiatRates(HashMap(Formats.rates))
        waitUntil(::atPastRates)
        assertTrue(atPastRates())
        assertEquals(1, asked.get())
    }

    @Test fun inBitcoinTheNoteSaysEveryPricedRecordTookTodaysRate() {
        a.currency.setDisplayCurrency("BTC")
        idle()
        // Seven purchases and two sales; the fee has no price to count.
        assertEquals(9, a.records.shownAtTodaysRate())
        assertTrue(texts().toString(), texts().contains(note(9, "BTC")))
        show("analytics")
        assertTrue(texts().toString(), texts().contains(note(9, "BTC")))
    }

    /** In ether, as in bitcoin: there are no rates of past days, so every priced record takes today's. */
    @Test fun inEtherTheNoteSaysEveryPricedRecordTookTodaysRate() {
        a.currency.saveFiatRates(HashMap(Formats.rates).apply { put("ETH", 1 / ETHER) })
        a.currency.setDisplayCurrency("ETH")
        idle()
        assertEquals(9, a.records.shownAtTodaysRate())
        assertTrue(texts().toString(), texts().contains(note(9, "ETH")))
        val dollars = a.records.analyticsSnapshot().invested
        assertEquals("at today's rate", dollars, a.records.shownSnapshot().invested, 1e-6)
        assertTrue(texts().toString(), texts().any { it.startsWith("Ξ") })
        assertEquals(0, asked.get())
    }

    @Test fun withoutTheRatesOfPastDaysTheNoteSaysSo() {
        val tried = AtomicInteger()
        val offline = FxHistory.Source { _, _, _ ->
            tried.incrementAndGet()
            throw java.io.IOException("offline")
        }
        AppContainer.of(a).replaceFxHistory(FxHistory(File(a.cacheDir, "fx-offline"), offline))
        a.currency.setDisplayCurrency("EUR")
        idle()
        assertTrue("drawn at today's rate at once", texts().contains(note(9, "EUR")))
        waitUntil { tried.get() > 0 }
        // A moment for the failed answer to come back to the main thread.
        val until = System.currentTimeMillis() + 200
        waitUntil { System.currentTimeMillis() > until }
        assertEquals(1, tried.get())
        assertTrue(texts().toString(), texts().contains(note(9, "EUR")))
    }

    @Test fun inDollarsOrWithEveryDayKnownThereIsNoNote() {
        assertTrue(texts().none { it.contains("по сегодняшнему курсу") })
        inEuros()
        assertEquals(0, a.records.shownAtTodaysRate())
        assertTrue(texts().none { it.contains("по сегодняшнему курсу") })
        show("analytics")
        assertTrue(texts().none { it.contains("по сегодняшнему курсу") })
    }

    /**
     * The history chart counts each past day at the rate of that day: every one reads 0.8 / 0.93 of the chart in
     * dollars. Now is worth what it is worth at today's rate, as on the home page.
     */
    @Test fun theChartCountsEachPastDayAtTheRateOfThatDay() {
        show("history")
        waitUntil { chart() != null }
        val dollars = chart()!!.points
        assertTrue(dollars.size > 2)
        inEuros()
        show("history")
        waitUntil { atPastRates(dollars, chart()!!.points) }
        val euros = chart()!!.points
        assertTrue("every past day at its rate", atPastRates(dollars, euros))
        assertEquals("now, at today's rate", dollars.last().value!!, euros.last().value!!, 1e-6)
    }

    /** On «Аналитика», whose figures are counted again in place, the chart is counted again when the rates come. */
    @Test fun theChartOnScreenIsCountedAgainWhenTheRatesOfPastDaysCome() {
        val gate = CountDownLatch(1)
        val gated = FxHistory.Source { _, from, to ->
            gate.await(5, TimeUnit.SECONDS)
            generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.associateWith { PAST }
        }
        AppContainer.of(a).replaceFxHistory(FxHistory(File(a.cacheDir, "fx-gated"), gated))
        show("analytics")
        waitUntil { chart() != null }
        val dollars = chart()!!
        a.currency.setDisplayCurrency("EUR")
        waitUntil { chart() !== dollars }
        val atTodaysRate = chart()!!.points
        assertEquals("before the rates come, today's rate", dollars.points[1].invested, atTodaysRate[1].invested, 0.0)
        gate.countDown()
        waitUntil { atPastRates(dollars.points, chart()!!.points) }
        assertTrue(atPastRates(dollars.points, chart()!!.points))
    }

    /**
     * The purchases table and a coin's operations say each record at the rate of its day, as the pages count it: 0.8
     * euro for each dollar of its day. The rows keep the stored records, for editing.
     */
    @Test fun theRowsSayEachRecordAtTheRateOfItsDay() {
        inEuros()
        show("purchases")
        val rows = a.models.purchasesModel().state.value.lines
        assertEquals(7, rows.size)
        for (row in rows) {
            val p = row.purchase
            assertTrue("the stored ${p.id}", a.records.purchases.any { it === p })
            assertEquals(p.id, Formats.moneyIn(p.price * PAST, "EUR"), row.price)
            assertEquals(p.id, Formats.moneyIn(p.invested * PAST, "EUR"), row.invested)
        }
        a.models.assetModel().tab = AssetTab.OPERATIONS
        a.nav.selectedCoinId = "bitcoin"
        a.render()
        idle()
        val lines = a.models.assetModel().state.value.ledger.associateBy { it.key }
        val bought = a.records.purchases.first { it.id == "v1" }
        assertSame(bought, lines.getValue("p:v1").purchase)
        assertEquals(listOf(Formats.unitPriceIn(58000 * PAST, "EUR"), Formats.moneyIn(24400 * PAST, "EUR")),
            (lines.getValue("p:v1").detail as UiText.Resource).args)
        val sold = a.records.balanceOperations.first { it.id == "s1" }
        assertSame(sold, lines.getValue("o:s1").operation)
        assertEquals(listOf(Formats.unitPriceIn(71000 * PAST, "EUR"), Formats.moneyIn(3540 * PAST, "EUR")),
            (lines.getValue("o:s1").detail as UiText.Resource).args)
    }

    /** The purchases table on screen is drawn again when the rates of past days come. */
    @Test fun thePurchasesOnScreenAreDrawnAgainWhenTheRatesOfPastDaysCome() {
        val gate = CountDownLatch(1)
        val gated = FxHistory.Source { _, from, to ->
            gate.await(5, TimeUnit.SECONDS)
            generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.associateWith { PAST }
        }
        AppContainer.of(a).replaceFxHistory(FxHistory(File(a.cacheDir, "fx-gated"), gated))
        show("purchases")
        a.currency.setDisplayCurrency("EUR")
        idle()
        val first = a.records.purchases.first { it.id == "v1" }
        fun row() = a.models.purchasesModel().state.value.lines.first { it.purchase === first }
        assertEquals("before the rates come, today's rate", Formats.money(first.invested), row().invested)
        gate.countDown()
        waitUntil(::atPastRates)
        assertEquals(Formats.moneyIn(first.invested * PAST, "EUR"), row().invested)
    }

    @Test fun inDollarsAndBitcoinNothingIsAsked() {
        show("insights")
        assertSame(a.records.analyticsSnapshot(), a.records.shownSnapshot())
        a.currency.setDisplayCurrency("BTC")
        assertNotSame("counted again for bitcoin", a.records.analyticsSnapshot(), a.records.shownSnapshot())
        idle()
        val dollars = a.records.analyticsSnapshot().invested
        assertEquals("at today's rate", dollars, a.records.shownSnapshot().invested, 1e-6)
        assertEquals(0, asked.get())
    }

    private companion object {
        /** Euros for a dollar on every past day, and today (the fixture's rate). */
        const val PAST = 0.8
        const val NOW = 0.93

        /** Dollars for an ether today. */
        const val ETHER = 2_500.0
    }
}
