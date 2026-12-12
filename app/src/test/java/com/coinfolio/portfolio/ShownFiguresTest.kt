package com.coinfolio.portfolio

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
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
 * with the rates of past days brought in the background (FxHistory); what is stored and what the widget and the
 * daily summary keep stays in dollars. The fixture's portfolio (ScreensVisualTest), 0.93 euro for a dollar today and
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
        assertSame(a.records.analyticsSnapshot(), top.storedSnapshot())
        assertNotSame(top.snapshot(), top.storedSnapshot())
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

    @Test fun theWidgetAndTheDailySummaryKeepDollars() {
        inEuros()
        show("portfolio")
        val prefs = a.getSharedPreferences("coinfolio_summary_v1", Context.MODE_PRIVATE)
        val saved = JSONObject(prefs.getString("snapshot", null)!!)
        assertEquals("EUR", saved.getString("currency"))
        val coins = saved.getJSONArray("coins")
        val bitcoin = (0 until coins.length()).map { coins.getJSONObject(it) }.first { it.getString("id") == "bitcoin" }
        val stored = a.records.holding("bitcoin")!!
        assertEquals(stored.cost, bitcoin.getDouble("cost"), 1e-9)
        assertEquals(stored.realized, bitcoin.getDouble("realized"), 1e-9)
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
    }
}
