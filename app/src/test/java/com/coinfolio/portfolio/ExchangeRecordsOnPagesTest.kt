package com.coinfolio.portfolio

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ExchangeDayPrices
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * The owner's portfolio of exchanges alone, in the real MainActivity: nothing recorded by hand, and a Bybit counted
 * in it that was first seen on 5 March 2026 with half a bitcoin at $60 000, 2 ether at $3 000, 1 000 USDT and 300
 * NEWT (no coin the app knows) at $0.50. The app takes them as bought that day at those prices ($37 000), so the home
 * page says what is invested and the result as for coins written down by hand; the coins are counted once, at the
 * app's prices ($68 400 and $3 140; USDT, which it has no price of, as Bybit prices it); NEWT stays an asset of the
 * exchange's alone, added at its price ($150).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeRecordsOnPagesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val activity: MainActivity get() = controller.get()
    private val bybit = Exchanges.BYBIT

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        // On the test's own thread, and with no source of past prices: the prices the exchange told are used.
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

    /** The activity goes and what it left scheduled runs (see PageHeadingTest); the phone keeps no exchange. */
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

    private fun texts(root: View = page()) = UiNodes.texts(root).map { it.value }

    /** The coins listed, as a screen reader says each row. */
    private fun rows() = UiNodes.all(page()).map { it.description }.filter { it.startsWith(ROW) }

    /** The home page, drawn anew. */
    private fun home(): List<String> {
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        settle()
        return texts()
    }

    private fun at(day: String) =
        LocalDate.parse(day).atTime(NOON, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Bybit, counted in the open portfolio, read at [time]: "BTC 0.5 at 60000". */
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
        bybitHolds(at("2026-03-05"), "BTC 0.5 at 60000", "ETH 2 at 3000", "USDT 1000 at 1", "NEWT 300 at 0.4")
        bybitHolds(System.currentTimeMillis() - MINUTE, "BTC 0.5 at 68000", "ETH 2 at 3100", "USDT 1000 at 1",
            "NEWT 300 at 0.5")
        settle()
    }

    private fun money(value: Double) = Formats.money(value)

    @Test fun whatIsInvestedAndTheResultAreCountedFromTheExchangesHistory() {
        val before = home()
        assertFalse("Nothing is invested yet: $before", before.contains(money(INVESTED)))

        theOwnersBybit()
        val shown = home().takeWhile { it != TABS }

        assertTrue("The value, each coin once: $shown", shown.contains(money(VALUE)))
        assertTrue("Invested: $shown", shown.contains(money(INVESTED)))
        assertTrue("The result: $shown", shown.any { it.contains(money(VALUE - NEWT - INVESTED)) })
        val note = shown.single { it.startsWith("В стоимости — ") }
        assertTrue("Only NEWT is still the exchange's alone: $note", note.startsWith("В стоимости — ${money(NEWT)} "))
    }

    /** Read while the home page is on screen, with no change of the ledger: the page is drawn again by itself. */
    @Test fun anExchangeReadWhileThePageIsShownIsCountedOnIt() {
        home()

        theOwnersBybit()

        assertTrue(texts().toString(), texts().contains(money(INVESTED)))
    }

    /** The widget and the daily summary are told the portfolio as its home page counts it. */
    @Test fun theWidgetSaysWhatTheHomePageSays() {
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val widget = widgets.createWidget(PortfolioWidget::class.java, R.layout.widget_portfolio)
        theOwnersBybit()

        val shown = home()

        assertTrue("The day's card of a portfolio with records: $shown", shown.any { it.startsWith(TODAY) })
        val said = widgets.getViewFor(widget).findViewById<TextView>(R.id.widget_value).text.toString()
        assertEquals("With USDT at the price Bybit tells, as on the page", money(VALUE), said)
    }

    @Test fun eachCoinIsOneRowWithItsResultAndWhereItIs() {
        theOwnersBybit()
        home()

        val rows = rows()
        assertEquals(rows.toString(), COINS, rows.size)
        val bitcoin = rows.single { it.contains("BTC") }
        assertTrue(bitcoin, bitcoin.contains(money(HALF_A_BITCOIN)))
        assertTrue("Where it is: $bitcoin", bitcoin.contains("На Bybit"))
        assertFalse(bitcoin, bitcoin.contains("Цена покупки неизвестна"))
        assertFalse(bitcoin, bitcoin.contains("двойной счёт"))
        val usdt = rows.single { it.contains("USDT") }
        assertTrue("At the price Bybit tells: $usdt", usdt.contains(money(DOLLARS)))
        assertTrue("And the row says that price: ${texts()}", texts().any { it.endsWith(Formats.unitPrice(1.0)) })
        val newt = rows.single { it.contains("NEWT") }
        assertTrue("An asset of the exchange's alone, as before: $newt", newt.contains("Цена покупки неизвестна"))
    }

    @Test fun theCoinsPageCountsThemAndSaysSo() {
        theOwnersBybit()
        home()
        val row = UiNodes.all(page()).firstOrNull { it.description.startsWith(ROW) && it.description.contains("BTC") }
        assertNotNull(rows().toString(), row)
        assertTrue(row!!.click())
        settle()

        val shown = texts()
        assertEquals("bitcoin", fixture.get("selectedCoinId"))
        assertTrue("The position: $shown", shown.contains(money(HALF_A_BITCOIN)))
        assertTrue("Its result: $shown", shown.any { it.contains(money(HALF_A_BITCOIN - 30_000.0)) })
        assertTrue(shown.toString(), shown.any { it.startsWith("Эти монеты уже посчитаны на этой странице") })
        assertFalse(shown.toString(), shown.any { it.contains("Цена покупки монет на биржах неизвестна") })
        assertFalse(shown.toString(), shown.any { it.contains("посчитаны дважды") })
    }

    /** The app has no price of USDT here: its page says the price Bybit tells, as its row does. */
    @Test fun theCoinsPageSaysThePriceItsExchangeTells() {
        theOwnersBybit()
        home()
        val row = UiNodes.all(page()).first { it.description.startsWith(ROW) && it.description.contains("USDT") }
        assertTrue(row.click())
        settle()

        val shown = texts()
        assertEquals("tether", fixture.get("selectedCoinId"))
        assertTrue("The position: $shown", shown.contains(money(DOLLARS)))
        val price = Formats.unitPrice(1.0)
        assertTrue("The price: $shown", shown.any { it.endsWith("цена $price") || it == "Цена $price" })
    }

    /**
     * The fixture's Binance comes to the portfolio; its trades are not read through, so what it holds (0.31 bitcoin,
     * 1 250.40 USDT and more, 30 029.40 at its prices) is added over the records as before: to the value alone.
     */
    @Test fun anExchangeNotReadThroughYetIsAddedOverWhatIsCounted() {
        theOwnersBybit()
        Exchanges.setBook(app, Exchanges.BINANCE, null)
        settle()

        val shown = home().takeWhile { it != TABS }
        assertTrue("Invested is Bybit's history alone: $shown", shown.contains(money(INVESTED)))
        assertTrue("The value: $shown", shown.contains(money(VALUE + BINANCE)))
        val bitcoin = rows().single { it.contains("BTC") }
        assertTrue(bitcoin, bitcoin.contains(money(HALF_A_BITCOIN + BITCOIN_ON_BINANCE)))
        val note = "На Binance, Bybit · у части монет цена покупки неизвестна"
        assertTrue("Where it is, and nothing of counting twice: $bitcoin", bitcoin.endsWith(note))
        assertFalse(bitcoin, bitcoin.contains("двойной счёт"))

        assertTrue(UiNodes.all(page()).first { it.description == bitcoin }.click())
        settle()
        val page = texts()
        val all = "${Formats.quantity(0.81)} BTC на ${money(HALF_A_BITCOIN + BITCOIN_ON_BINANCE)}"
        assertTrue("Half a bitcoin counted and 0.31 over it: $page", page.any { it.contains(all) })
        assertFalse(page.toString(), page.any { it.contains("посчитаны дважды") })
    }

    /** The user's own lists show the user's own records: nothing of the exchanges' is listed to be edited. */
    @Test fun theListOfPurchasesIsTheUsersOwn() {
        theOwnersBybit()
        activity.records.purchases += Portfolio.Purchase("own", "bitcoin", 0.25, 40_000.0, "2026-02-01", 10_000.0)
        activity.events.onLedgerSnapshot(true, true)
        settle()
        fixture.set("selectedSection", "purchases")
        fixture.invoke("render")
        settle()

        val shown = texts()
        assertTrue(shown.toString(), shown.any { it.contains(money(10_000.0)) })
        assertFalse("Bybit's bitcoin is no purchase to edit: $shown", shown.any { it.contains(money(30_000.0)) })
    }

    @Test fun whatIsWrittenDownByHandIsCountedWithItAndMayBeTheSameCoins() {
        theOwnersBybit()
        activity.records.purchases += Portfolio.Purchase("own", "bitcoin", 0.25, 40_000.0, "2026-02-01", 10_000.0)
        activity.events.onLedgerSnapshot(true, true)
        settle()

        val shown = home().takeWhile { it != TABS }
        assertTrue("Invested: $shown", shown.contains(money(INVESTED + 10_000.0)))
        assertTrue("The value: $shown", shown.contains(money(VALUE + HALF_A_BITCOIN / 2)))
        val bitcoin = rows().single { it.contains("BTC") }
        assertTrue(bitcoin, bitcoin.contains("возможен двойной счёт"))
        assertEquals("What is stored is the user's own", listOf("own"), activity.records.purchases.map { it.id })
    }

    /**
     * As before the histories were read: a coin written down by hand, here with records that do not add up (more
     * sold than bought), that an exchange holds over the records is still said with how much of the row is the
     * exchange's.
     */
    @Test fun aCoinOfTheRecordsThatAnExchangeHoldsOverThemKeepsItsNote() {
        activity.records.purchases += Portfolio.Purchase("own", "solana", 2.0, 100.0, "2026-02-01", 200.0)
        activity.records.balanceOperations +=
            Portfolio.BalanceOperation("gone", "solana", Portfolio.SALE, -3.0, "2026-02-02", "", 150.0, 450.0)
        activity.events.onLedgerSnapshot(true, true)
        Exchanges.setBook(app, Exchanges.BINANCE, null)
        settle()
        home()

        val solana = rows().single { it.contains("SOL") }

        val counted = activity.records.held().covers(Exchanges.BINANCE, "SOL")
        assertFalse("Binance's history is not read: nothing is counted of it", counted)
        assertTrue(solana, solana.contains("В т. ч. ${Formats.quantity(45.0)} SOL на Binance"))
    }

    @Test fun anExchangeMovedToAnotherPortfolioTakesItsRecordsAlong() {
        theOwnersBybit()
        assertTrue(home().contains(money(INVESTED)))

        Exchanges.setBook(app, bybit, "b1")
        settle()

        val shown = home()
        assertFalse(shown.toString(), shown.contains(money(INVESTED)))
        assertFalse(shown.toString(), shown.contains(money(VALUE)))
        assertSame(activity.records.purchases, activity.records.countedPurchases())
    }

    /** A coin the user keeps under the exchange's ticker is the coin its balance is: the records follow. */
    @Test fun theRecordsAreWorkedOutAgainWhenTheCoinsKeptChange() {
        theOwnersBybit()
        assertTrue(activity.records.countedPurchases().any { it.coin == "bitcoin" })

        val wrapped = Portfolio.Asset("wrapped-thing", "BTC", "A coin called BTC", "W")
        activity.records.customAssets[wrapped.id] = wrapped
        activity.events.onLedgerSnapshot(false, true)
        settle()

        val coins = activity.records.countedPurchases().map { it.coin }
        assertTrue(coins.toString(), coins.contains("wrapped-thing"))
        assertFalse(coins.toString(), coins.contains("bitcoin"))
    }

    @Test fun signingOutDropsWhatWasAdded() {
        theOwnersBybit()
        assertFalse(activity.records.held().same(HeldRecords.NONE))

        activity.switcher.switchAccount(null as FirebaseUser?)

        assertSame(HeldRecords.NONE, activity.records.held())
        assertSame(activity.records.purchases, activity.records.countedPurchases())
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SETTLE_STEPS = 4
        const val STEP_MS = 250L
        const val NOON = 12
        const val MINUTE = 60_000L
        const val ROW = "Позиция "
        const val TABS = "Активы"
        const val TODAY = "Что произошло сегодня"

        /** Bitcoin, ether, USDT and NEWT. */
        const val COINS = 4

        /** Half a bitcoin at the app's $68 400. */
        const val HALF_A_BITCOIN = 34_200.0
        const val DOLLARS = 1_000.0
        const val NEWT = 150.0

        /** What the fixture's Binance holds at its prices, and its 0.31 bitcoin at $68 400 of that. */
        const val BINANCE = 30_029.4
        const val BITCOIN_ON_BINANCE = 21_204.0

        /** 30 000 for the bitcoin, 6 000 for the ether and 1 000 for the dollars, as Bybit priced them in March. */
        const val INVESTED = 37_000.0

        /** 34 200 of bitcoin, 6 280 of ether, 1 000 of USDT and 150 of NEWT. */
        const val VALUE = 41_630.0
    }
}
