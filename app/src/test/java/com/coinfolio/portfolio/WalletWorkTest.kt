package com.coinfolio.portfolio

import android.appwidget.AppWidgetManager
import android.widget.TextView
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.wallets.AddressReading
import com.coinfolio.portfolio.data.wallets.Holding
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.count
import java.math.BigDecimal
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The connected wallets are read by WorkManager every six hours while any is connected, and the widget counts what was
 * found. No network here: what the addresses hold and the prices are the test's own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletWorkTest {
    private val app = RuntimeEnvironment.getApplication()
    private val repository get() = AppContainer.of(app).walletRepository
    private val work get() = WorkManager.getInstance(app)
    private val read = mutableListOf<String>()

    /** What each address holds, in coins of its network; null when the network does not answer. */
    private var held: Map<String, String?> = mapOf(BITCOIN to "0.02", LITECOIN to "3")
    private var age = 0L

    @Before fun start() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
        work.cancelUniqueWork(WalletWork.WORK).result.get()
        work.pruneWork().result.get()
        AppContainer.of(app).replaceWalletNetwork(
            { address ->
                read += address.address
                val network = Network.of(address.kind).single()
                val amount = held.getValue(address.address)
                val reading = if (amount == null) {
                    NetworkReading.Failed(network, "HTTP 503")
                } else {
                    NetworkReading.Read(network, listOf(Holding(network.coin, BigDecimal(amount))))
                }
                AddressReading(System.currentTimeMillis() - age, listOf(reading))
            },
            { ids ->
                PriceChain.Answer(CoinGeckoClient.MarketSnapshot(PRICES.filterKeys { it in ids }, emptyMap()), null)
            },
            Dispatchers.Unconfined,
        )
    }

    /** Connects a wallet that holds [address]; its id. */
    private fun connect(address: String, place: WalletPlace? = null): String {
        val followed = repository.follow(address, "", WalletChoice.New(Wallet.LEDGER)) as WalletBook.Follow.Followed
        repository.change { it.count(followed.address.owner, place) }
        return followed.address.owner
    }

    /** The reading that will run. */
    private fun planned(): List<WorkInfo> =
        work.getWorkInfosForUniqueWork(WalletWork.WORK).get().filter { !it.state.isFinished }

    private fun run(attempt: Int = 0): ListenableWorker.Result = runBlocking {
        TestListenableWorkerBuilder.from(app, WalletWork.WalletWorker::class.java)
            .setRunAttemptCount(attempt).build().doWork()
    }

    @Test fun theWalletsAreReadEverySixHoursWhileAnyIsConnected() {
        WalletWork.schedule(app)
        assertEquals(emptyList<WorkInfo>(), planned())

        val wallet = connect(BITCOIN)
        WalletWork.schedule(app)
        val plan = planned().single()
        assertEquals(TimeUnit.HOURS.toMillis(6), plan.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, plan.constraints.requiredNetworkType)
        assertTrue(plan.constraints.requiresBatteryNotLow())

        WalletWork.schedule(app)
        assertEquals("What is planned is kept, not moved", plan.id, planned().single().id)

        repository.change { it.disconnect(wallet) }
        WalletWork.schedule(app)
        assertEquals(emptyList<WorkInfo>(), planned())
    }

    @Test fun aReadingInTheBackgroundIsKept() {
        connect(BITCOIN)
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(listOf(BITCOIN), read)
        val kept = AppContainer.of(app).wallets.reading("1")!!.networks.single().held.single()
        assertEquals(BigDecimal("0.02"), kept.amount)
        assertEquals(mapOf("bitcoin" to 100_000.0), repository.state.value.prices?.usd)
    }

    /** The app was open within the hour: the nodes are not asked again. An address never read is. */
    @Test fun whatWasReadWithinTheHourIsNotReadAgain() {
        connect(BITCOIN)
        run()
        read.clear()
        assertEquals(ListenableWorker.Result.success(), run())
        assertEquals(emptyList<String>(), read)

        connect(LITECOIN)
        run()
        assertEquals(setOf(BITCOIN, LITECOIN), read.toSet())
    }

    @Test fun whatWasReadLongerAgoIsReadAgain() {
        connect(BITCOIN)
        age = TimeUnit.MINUTES.toMillis(61)
        run()
        run()
        assertEquals(listOf(BITCOIN, BITCOIN), read)
    }

    @Test fun aReadingNoNodeAnswersIsTriedAgainTwice() {
        connect(BITCOIN)
        connect(LITECOIN)
        held = mapOf(BITCOIN to null, LITECOIN to null)
        age = TimeUnit.HOURS.toMillis(2)
        assertEquals(ListenableWorker.Result.retry(), run(attempt = 0))
        assertEquals(ListenableWorker.Result.retry(), run(attempt = 1))
        assertEquals("Then it waits for its next time", ListenableWorker.Result.success(), run(attempt = 2))

        held = mapOf(BITCOIN to null, LITECOIN to "3")
        assertEquals("One network down is told as such", ListenableWorker.Result.success(), run(attempt = 0))
    }

    @Test fun withNoWalletLeftTheReadingStopsItself() {
        val wallet = connect(BITCOIN)
        WalletWork.schedule(app)
        repository.change { it.disconnect(wallet) }
        assertEquals(1, planned().size)

        assertEquals(ListenableWorker.Result.success(), run())

        assertEquals(emptyList<WorkInfo>(), planned())
        assertEquals(emptyList<String>(), read)
    }

    /**
     * The app last showed half a bitcoin recorded (at 60 000) and 1 500 of exchanges and wallets, 500 of it the Ledger
     * that is counted in the main portfolio: it holds 2 000 now. The one of another portfolio is not counted here.
     */
    @Test fun theWidgetCountsWhatTheWalletsHoldNow() {
        connect(BITCOIN, WalletPlace(null))
        connect(LITECOIN, WalletPlace("trips"))
        val records = listOf(DailySummary.Coin("bitcoin", "BTC", 0.5, 25_000.0, 0.0, 60_000.0))
        val counted = DailySummary.Counted(records, emptyMap(), 1_500.0, DailySummary.Wallets(null, 500.0))
        DailySummary.save(app, "uid-1", counted, false, 1_000L)
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val widget = widgets.createWidget(PortfolioWidget::class.java, R.layout.widget_portfolio)
        val value = { widgets.getViewFor(widget).findViewById<TextView>(R.id.widget_value).text.toString() }
        PortfolioWidget.updateAll(app)
        assertEquals(Formats.money(31_500.0), value())

        run()

        assertEquals(Formats.money(30_000.0 + 1_000.0 + 2_000.0), value())
    }

    private companion object {
        const val BITCOIN = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        const val LITECOIN = "ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea"
        val PRICES = mapOf("bitcoin" to 100_000.0, "litecoin" to 100.0)
    }
}
