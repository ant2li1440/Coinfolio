package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeDayPrices
import com.coinfolio.portfolio.data.ExchangeHistories
import com.coinfolio.portfolio.data.ExchangeTrade
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.TradeFill
import com.coinfolio.portfolio.data.TradePage
import com.coinfolio.portfolio.data.TradeSource
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetTab
import com.google.firebase.FirebaseApp
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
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
import org.robolectric.shadows.ShadowDialog

/**
 * The records worked out of the exchanges' histories are shown for what they are, in the real MainActivity: a
 * coin's «Операции» list them with their exchange and say which are the app's estimates; a trade the exchange told
 * is not to be opened, an estimate opens to be corrected; the coin's row and page say that what was paid for it is
 * an estimate when a record of it is one. Nothing is written down by hand unless a test says so.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeRecordsMarksTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val activity: MainActivity get() = controller.get()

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

    private fun page() = fixture.get("pageView") as View

    private fun texts() = UiNodes.texts(page()).map { it.value }

    /** All that a screen reader is told on the page, whether it can be tapped or not. */
    private fun said() = UiNodes.descriptions(page())

    /** What can be tapped on the page, as a screen reader says it. */
    private fun tappable() = UiNodes.all(page()).map { it.description }

    private fun rows() = tappable().filter { it.startsWith(ROW) }

    private fun home() {
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        settle()
    }

    /** The page of the coin with [ticker], opened from its row of the home page; its «Операции» if [operations]. */
    private fun open(ticker: String, operations: Boolean = true) {
        home()
        val row = UiNodes.all(page()).firstOrNull { it.description.startsWith(ROW) && it.description.contains(ticker) }
        assertNotNull(rows().toString(), row)
        assertTrue(row!!.click())
        settle()
        if (!operations) return
        activity.models.assetModel().tab = AssetTab.OPERATIONS
        fixture.invoke("render")
        settle()
    }

    private fun at(day: String) =
        LocalDate.parse(day).atTime(NOON, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** [exchange], counted in the open portfolio, read at [time]: "BTC 0.5 at 60000". */
    private fun holds(exchange: String, time: Long, vararg held: String) {
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "fixture").commit()
        Exchanges.setBook(app, exchange, null)
        Exchanges.keep(app, Exchanges.Snapshot(exchange, time, held.map {
            val words = it.split(' ')
            Exchanges.Balance(words[0], words[1].toDouble(), words.getOrNull(3)?.toDouble())
        }))
    }

    /** Bybit, whose trades the app does not read: first seen in March, read again a minute ago. */
    private fun theOwnersBybit(etherNow: Int = 2) {
        holds(Exchanges.BYBIT, at(SEEN), "BTC 0.5 at 60000", "ETH 2 at 3000")
        holds(Exchanges.BYBIT, System.currentTimeMillis() - MINUTE, "BTC 0.5 at 68000", "ETH $etherNow at 3100")
        settle()
    }

    /**
     * OKX, whose trades the app reads: first seen on 1 March with 40 000 USDT; on 5 March half a bitcoin was bought
     * there for 30 000 of them, which its history tells; read again a minute ago.
     */
    private fun theOwnersOkx() {
        holds(Exchanges.OKX, at("2026-03-01"), "USDT 40000 at 1")
        val bought = ExchangeTrade("t1", at(SEEN), "BTC", "USDT", TradeFill(true, 0.5, 60_000.0), null)
        ExchangeHistories.readTrades(app, Exchanges.OKX) {
            object : TradeSource {
                override fun trades(cursor: String, held: Set<String>) = TradePage(listOf(bought), "next", false)
            }
        }
        holds(Exchanges.OKX, System.currentTimeMillis() - MINUTE, "BTC 0.5 at 68000", "USDT 10000 at 1")
        settle()
    }

    /** Coins that were on the exchange when the app first saw it: bought that day at its price, by the app's guess. */
    @Test fun coinsTheAppFirstSawOnAnExchangeAreListedAsItsEstimate() {
        theOwnersBybit()

        open("BTC")

        val line = "Покупка 05-03-2026. +0,5. Bybit · оценка. Исправить"
        assertTrue(said().toString(), said().contains(line))
        assertTrue("It opens to be corrected: ${tappable()}", tappable().contains(line))
        assertTrue(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_estimate_note)))
        assertFalse(texts().toString(), texts().contains(Texts.get(app, R.string.no_coin_operations)))
    }

    /** One of the two ether is no longer there: sold at the price of the day the app noticed, by its guess. */
    @Test fun coinsThatLeftAnExchangeAreListedAsSoldByItsEstimate() {
        theOwnersBybit(etherNow = 1)

        open("ETH")

        val lines = said().filter { it.endsWith("Bybit · оценка. Исправить") }
        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines.toString(), lines[0].startsWith("Продажа ") && lines[0].contains(". −1. "))
        assertEquals("Покупка 05-03-2026. +2. Bybit · оценка. Исправить", lines[1])
    }

    /** What the exchange's own history tells is no estimate, and is said so; what it does not tell is one. */
    @Test fun aTradeTheExchangeToldIsListedWithoutThatMark() {
        theOwnersOkx()

        open("BTC")

        assertTrue(said().toString(), said().contains("Покупка 05-03-2026. +0,5. OKX"))
        assertFalse("Read, not opened: ${tappable()}", tappable().contains("Покупка 05-03-2026. +0,5. OKX"))
        assertTrue(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_held_note)))
        assertFalse(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_estimate_note)))

        open("USDT")

        val quantity = Formats.quantity(40_000.0)
        assertTrue(said().toString(), said().contains("Покупка 01-03-2026. +$quantity. OKX · оценка. Исправить"))
        assertTrue(said().toString(), said().any { it.startsWith("Продажа 05-03-2026. ") && it.endsWith(". OKX") })
        assertTrue(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_estimate_note)))
    }

    /** A purchase written down by hand beside them is the user's own: it opens to be changed, as ever. */
    @Test fun whatIsWrittenDownByHandBesideThemStillOpens() {
        theOwnersBybit()
        activity.records.purchases += Portfolio.Purchase("own", "bitcoin", 0.25, 40_000.0, "2026-02-01", 10_000.0)
        activity.events.onLedgerSnapshot(true, true)
        settle()

        open("BTC")

        val written = "Покупка 01-02-2026. +0,25. Изменить или удалить"
        val own = UiNodes.all(page()).firstOrNull { it.description == written }
        assertNotNull(said().toString(), own)
        assertTrue(said().toString(), said().contains("Покупка 05-03-2026. +0,5. Bybit · оценка. Исправить"))
        val before = ShadowDialog.getShownDialogs().size
        assertTrue(own!!.click())
        settle()
        assertEquals("Its form opens", before + 1, ShadowDialog.getShownDialogs().size)
    }

    @Test fun theRowOfACoinSaysThatWhatWasPaidForItIsAnEstimate() {
        theOwnersBybit()
        theOwnersOkx()
        home()

        val ether = rows().single { it.contains("ETH") }
        assertTrue(ether, ether.endsWith("На Bybit · цена покупки — оценка"))
        val dollars = rows().single { it.contains("USDT") }
        assertTrue(dollars, dollars.endsWith("На OKX · цена покупки — оценка"))
    }

    /** Bought by a trade OKX told and nothing else: where it is, and no estimate to speak of. */
    @Test fun theRowOfACoinBoughtByTradesAloneSaysOnlyWhereItIs() {
        theOwnersOkx()
        home()

        val bitcoin = rows().single { it.contains("BTC") }
        assertTrue(bitcoin, bitcoin.endsWith("На OKX"))
    }

    @Test fun theCoinsPageSaysWhereItsEstimatesAreMarked() {
        theOwnersOkx()
        val marked = Texts.get(app, R.string.coin_held_estimates)

        open("USDT", operations = false)
        assertTrue(texts().toString(), texts().any { it.startsWith(COUNTED) && it.endsWith(marked) })

        open("BTC", operations = false)
        assertTrue(texts().toString(), texts().any { it.startsWith(COUNTED) })
        assertFalse("No record of it is an estimate: ${texts()}", texts().any { it.contains(marked) })
    }

    /** Taps the line of «Операции» said as [line]. */
    private fun tap(line: String) {
        val found = UiNodes.all(page()).firstOrNull { it.description == line }
        assertNotNull(said().toString(), found)
        assertTrue(found!!.click())
        settle()
    }

    /** An estimate's line opens its form; the price and the day said there are what the coin is counted at. */
    @Test fun anEstimateIsCorrectedFromItsLineAndTheLineSaysSo() {
        theOwnersBybit()
        open("BTC")
        val before = ShadowDialog.getShownDialogs().size

        tap("Покупка 05-03-2026. +0,5. Bybit · оценка. Исправить")

        assertEquals(before + 1, ShadowDialog.getShownDialogs().size)
        val form = ShadowDialog.getLatestDialog()
        assertEquals("Исправить оценку", UiDialogs.title(form))
        val shown = UiNodes.texts(form.window!!.decorView).map { it.value }
        assertTrue("The coin by its ticker: $shown", shown.contains("Цена за 1 BTC, USD"))
        val fields = UiDates.fields(form.window!!.decorView)
        fields[0].type("10-05-2023")
        fields[1].type("20000")
        UiDialogs.positive(form).press()
        settle()

        assertFalse(form.isShowing)
        val corrected = "Покупка 10-05-2023. +0,5. Bybit · исправлено. Исправить"
        assertTrue(said().toString(), tappable().contains(corrected))
        assertFalse(said().toString(), said().any { it.endsWith("Bybit · оценка. Исправить") })
        assertTrue(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_corrected_note)))
        assertFalse(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_estimate_note)))
        val paid = Formats.moneyIn(10_000.0, "USD")
        assertTrue("Half a bitcoin at 20 000: ${texts()}", texts().any { it.contains(paid) })

        home()

        val bitcoin = rows().single { it.contains("BTC") }
        assertTrue("No estimate is left in it: $bitcoin", bitcoin.endsWith("На Bybit"))
        val ether = rows().single { it.contains("ETH") }
        assertTrue("The ether's is still one: $ether", ether.endsWith("На Bybit · цена покупки — оценка"))
    }

    /** Amounts hidden by the eye: the form, which is all amounts, does not open. */
    @Test fun withAmountsHiddenAnEstimateDoesNotOpen() {
        theOwnersBybit()
        open("BTC")
        activity.amounts.balancesHidden = true
        val before = ShadowDialog.getShownDialogs().size

        tap("Покупка 05-03-2026. +0,5. Bybit · оценка. Исправить")

        assertEquals(before, ShadowDialog.getShownDialogs().size)
    }

    /** «Вернуть оценку» in the form of a corrected estimate gives the record back to the app's guess. */
    @Test fun aCorrectedEstimateIsGivenBackFromItsLine() {
        theOwnersBybit()
        open("BTC")
        tap("Покупка 05-03-2026. +0,5. Bybit · оценка. Исправить")
        val first = ShadowDialog.getLatestDialog()
        UiDates.fields(first.window!!.decorView)[1].type("20000")
        UiDialogs.positive(first).press()
        settle()

        tap("Покупка 05-03-2026. +0,5. Bybit · исправлено. Исправить")
        val again = ShadowDialog.getLatestDialog()
        assertTrue("Another form", again !== first && again.isShowing)
        UiDialogs.neutral(again).press()
        settle()

        assertFalse(again.isShowing)
        assertTrue(said().toString(), tappable().contains("Покупка 05-03-2026. +0,5. Bybit · оценка. Исправить"))
        assertTrue(texts().toString(), texts().contains(Texts.get(app, R.string.ledger_estimate_note)))
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SETTLE_STEPS = 4
        const val STEP_MS = 250L
        const val MINUTE = 60_000L
        const val NOON = 12
        const val ROW = "Позиция "
        const val SEEN = "2026-03-05"
        const val COUNTED = "Эти монеты уже посчитаны на этой странице"
    }
}
