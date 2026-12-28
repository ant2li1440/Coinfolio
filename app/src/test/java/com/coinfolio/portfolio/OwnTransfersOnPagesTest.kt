package com.coinfolio.portfolio

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.ExchangeDayPrices
import com.coinfolio.portfolio.data.ExchangeHistories
import com.coinfolio.portfolio.data.ExchangeTrade
import com.coinfolio.portfolio.data.ExchangeTransfer
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecordsRepository
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.TradeFill
import com.coinfolio.portfolio.data.TradePage
import com.coinfolio.portfolio.data.TradeSource
import com.coinfolio.portfolio.data.TransferMark
import com.coinfolio.portfolio.data.TransferPage
import com.coinfolio.portfolio.data.TransferSource
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import com.coinfolio.portfolio.data.wallets.ownIn
import com.coinfolio.portfolio.data.wallets.worthOver
import com.google.firebase.FirebaseApp
import java.io.File
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * One bitcoin bought on Binance for $40 000, of which 0.4 were sent to a Ledger of the same portfolio, in the real
 * MainActivity with nothing recorded by hand: the home page, the coin's page and the widget count the bitcoin once,
 * wherever it lies, with what was paid for it, and nothing as sold. What the Ledger had from elsewhere is in the value
 * alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OwnTransfersOnPagesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val activity: MainActivity get() = controller.get()
    private val binance = Exchanges.BINANCE

    private lateinit var apps: HeldRecordsRepository

    /** What the Ledger's address holds when it is read. */
    private var there = "0.4"

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val container = AppContainer.of(app)
        val nowhere = ExchangeDayPrices.Finder { DayPrices { _, _ -> null } }
        apps = container.heldRecords
        val held = HeldRecordsRepository(app, nowhere, Dispatchers.Unconfined, container.wallets::ownIn)
        container.replaceHeldRecords(held)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        activity.records.purchases.clear()
        activity.records.balanceOperations.clear()
        activity.records.forgetFigures()
        for (exchange in Exchanges.ALL) Exchanges.disconnect(app, exchange)
        container.replaceWalletNetwork(
            {
                val held = listOf(Holding(Network.BITCOIN.coin, BigDecimal(there)))
                AddressReading(System.currentTimeMillis(), listOf(NetworkReading.Read(Network.BITCOIN, held)))
            },
            { ids ->
                val usd = mapOf("bitcoin" to BITCOIN).filterKeys { it in ids }
                PriceChain.Answer(CoinGeckoClient.MarketSnapshot(usd, emptyMap()), null)
            },
            Dispatchers.Unconfined,
        )
        activity.held.start()
        binanceBoughtAndSent()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest); the phone keeps no exchange. */
    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        for (exchange in Exchanges.ALL) Exchanges.disconnect(app, exchange)
        AppContainer.of(app).walletRepository.forgetAll()
        File(app.filesDir, "exchange-history/day-prices.json").delete()
    }

    private fun at(day: String) =
        LocalDate.parse(day).atTime(NOON, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun binanceBoughtAndSent() {
        app.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(binance, "fixture").commit()
        Exchanges.setBook(app, binance, null)
        // The dollars it was bought with had come to Binance the day before, and none is left.
        Exchanges.keep(app, Exchanges.Snapshot(binance, at("2026-01-09"),
            listOf(Exchanges.Balance("USDT", 40_000.0, 1.0))))
        ExchangeHistories.readTrades(app, binance) {
            object : TradeSource {
                override fun trades(cursor: String, held: Set<String>) = TradePage(listOf(
                    ExchangeTrade("t1", at("2026-01-10"), "BTC", "USDT", TradeFill(true, 1.0, 40_000.0), null),
                ), "next", false)
            }
        }
        ExchangeHistories.readTransfers(app, binance) {
            object : TransferSource {
                override fun transfers(cursor: String, now: Long) = TransferPage(listOf(
                    ExchangeTransfer("w1", at("2026-02-01"), false, "BTC", 0.4, TransferMark.of(ADDRESS, "tx")),
                ), "next", false)
            }
        }
        Exchanges.keep(app, Exchanges.Snapshot(binance, System.currentTimeMillis() - MINUTE,
            listOf(Exchanges.Balance("BTC", 0.6, 68_000.0))))
    }

    /** The Ledger connected, read, and counted in the open portfolio. */
    private fun ledger() {
        val repository = AppContainer.of(app).walletRepository
        repository.follow(ADDRESS, "", WalletChoice.New(Wallet.LEDGER))
        runBlocking { repository.refresh() }
        repository.change { it.count("1", WalletPlace(null)) }
        settle()
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun page() = fixture.get("pageView") as View

    private fun texts() = UiNodes.texts(page()).map { it.value }

    private fun show(coin: String?): List<String> {
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", coin)
        fixture.invoke("render")
        settle()
        return texts()
    }

    /** The home page over its tabs, and the bitcoin's row as a screen reader says it. */
    private fun home(): Pair<List<String>, String> {
        val shown = show(null).takeWhile { it != TABS }
        return shown to UiNodes.all(page()).map { it.description }.single { it.startsWith(ROW) && it.contains("BTC") }
    }

    private fun money(value: Double) = Formats.money(value)

    @Test fun coinsSentToTheLedgerAreNotSoldAndAreCountedOnce() {
        val (before, gone) = home()
        assertTrue("Without the Ledger 0.4 are gone: $before", before.contains(money(0.6 * BITCOIN)))
        assertTrue(gone, gone.contains("На Binance"))

        ledger()
        val (shown, row) = home()
        assertTrue("The value: $shown", shown.contains(money(BITCOIN)))
        assertTrue("What was paid for all of it: $shown", shown.contains(money(PAID)))
        assertTrue("The result: $shown", shown.any { it.contains(money(BITCOIN - PAID)) })
        assertTrue(row, row.contains(money(BITCOIN)) && row.contains("На Binance, Ledger"))
        assertFalse(row, row.contains("двойной счёт") || row.contains("неизвестна") || row.contains("оценка"))

        val coin = show("bitcoin")
        assertTrue("The position: $coin", coin.contains(money(BITCOIN)))
        assertTrue(coin.toString(), coin.any { it.startsWith("Эти монеты уже посчитаны на этой странице") })
        assertFalse(coin.toString(), coin.any { it.contains("посчитаны дважды") })
    }

    @Test fun whatTheLedgerHadFromElsewhereIsInTheValueAlone() {
        there = "1.4"
        ledger()

        val (shown, row) = home()
        assertTrue("The value: $shown", shown.contains(money(2 * BITCOIN)))
        assertTrue("What was paid is known of one: $shown", shown.contains(money(PAID)))
        val note = shown.single { it.startsWith("В стоимости — ") }
        assertTrue(note, note.startsWith("В стоимости — ${money(BITCOIN)} "))
        assertTrue(row, row.contains("На Binance, Ledger · у части монет цена покупки неизвестна"))

        val coin = show("bitcoin")
        val part = "У части монет на биржах и в кошельках цена покупки неизвестна"
        assertTrue(coin.toString(), coin.any { it.contains(part) })
        assertFalse(coin.toString(), coin.any { it.contains("посчитаны дважды") })
    }

    /** A cent's worth is gone on the network's fee: too little to tell of, and no reason to doubt the count. */
    @Test fun aFeeOfTheNetworkRaisesNoDoubt() {
        there = "0.39999999"
        ledger()

        val (_, row) = home()

        assertTrue(row, row.contains("На Binance, Ledger"))
        assertFalse(row, row.contains("двойной счёт"))
    }

    /** The app's own way to the records, not the one put in its place here, knows of the app's wallets too. */
    @Test fun theAppAsksItsWalletsForWhatIsThere() {
        ledger()

        val told = runBlocking {
            withTimeout(WAIT_MS) {
                apps.held { HeldRecordsRepository.Open(null, emptyList()) }.first { it.purchases.isNotEmpty() }
            }
        }

        assertEquals(mapOf("bitcoin" to 0.4), told.stored)
    }

    @Test fun theWidgetCountsThemOnceToo() {
        there = "1.4"
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val widget = widgets.createWidget(PortfolioWidget::class.java, R.layout.widget_portfolio)
        fun said() = widgets.getViewFor(widget).findViewById<TextView>(R.id.widget_value).text.toString()
        ledger()
        home()
        assertEquals(money(2 * BITCOIN), said())

        val repository = AppContainer.of(app).walletRepository
        there = "0.9"
        runBlocking { repository.refresh() }
        DailySummary.walletsRead(app) { book, stored ->
            assertEquals(mapOf("bitcoin" to 0.4), stored)
            repository.state.value.worthOver(book, stored)
        }
        assertEquals("Half a bitcoin less", money(1.5 * BITCOIN), said())
    }

    private companion object {
        const val ADDRESS = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val NOON = 12
        const val MINUTE = 60_000L
        const val WAIT_MS = 10_000L
        const val DRAIN_MS = 1_000L
        const val SETTLE_STEPS = 6
        const val STEP_MS = 400L
        const val BITCOIN = 68_400.0
        const val PAID = 40_000.0
        const val ROW = "Позиция"
        const val TABS = "Активы"
    }
}
