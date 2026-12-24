package com.coinfolio.portfolio

import android.widget.FrameLayout
import android.widget.TextView
import androidx.work.ListenableWorker
import androidx.work.testing.TestWorkerBuilder
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import java.io.IOException
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * WorkManager's refresh of the widget (and of the daily summary) asks the app's own price sources in the app's order,
 * takes each coin's 24-hour move from the source that priced it, and tries again later while a coin is left without
 * a price because the main source failed. No network here: the sources are fakes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SummaryWorkerTest {
    private val app = RuntimeEnvironment.getApplication()
    private var currency = Formats.currency
    private var rounded = Formats.rounded

    /** Sources that each record the coins they were asked for. */
    private class Sources(vararg val asked: Recording) : QuoteSources {
        override val providers: List<PriceProvider> = asked.toList()
        override fun fiatRates(): Map<String, Double> = throw IOException("no rates")
    }

    /** Prices those of [prices] it is asked for, with [moves]; throws [failure] instead when one is given. */
    private class Recording(
        val prices: Map<String, Double>,
        val moves: Map<String, Double> = emptyMap(),
        val failure: String? = null,
    ) : PriceProvider {
        val asked = mutableListOf<Set<String>>()
        override fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot {
            asked += ids
            failure?.let { throw IOException(it) }
            return CoinGeckoClient.MarketSnapshot(prices.filterKeys { it in ids }, emptyMap(), emptyMap(),
                emptyMap(), moves)
        }
    }

    /** Half a bitcoin last priced at 60 000 (+20 % in a day) and two ether at 3 000: 36 000, up 5 000. */
    @Before fun holdings() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
        DailySummary.save(app, "uid-1", coins, mapOf("bitcoin" to 20.0), false, 1_000L)
    }

    private val coins = listOf(
        DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
        DailySummary.Coin("ethereum", "ETH", 2.0, 5000.0, 0.0, 3000.0),
    )

    @After fun restore() {
        Formats.currency = currency
        Formats.rounded = rounded
        OfflineQuotes.install(app)
    }

    private fun run(sources: Sources, attempt: Int): ListenableWorker.Result {
        AppContainer.of(app).replaceQuoteSources(sources)
        val now = Executor { it.run() }
        return TestWorkerBuilder.from(app, DailySummary.SummaryWorker::class.java, now)
            .setRunAttemptCount(attempt).build().doWork()
    }

    private fun widget(id: Int): String {
        val views = DailySummary.widgetViews(app).apply(app, FrameLayout(app))
        return views.findViewById<TextView>(id).text.toString()
    }

    private val noMove get() = Texts.get(app, R.string.change_24h_no_data)

    @Test fun theWidgetTakesPricesAndMovesFromTheAppsMainSource() {
        val main = Recording(mapOf("bitcoin" to 70000.0, "ethereum" to 2400.0),
            mapOf("bitcoin" to 25.0, "ethereum" to -20.0))
        val exchange = Recording(mapOf("bitcoin" to 1.0, "ethereum" to 1.0))
        assertEquals(ListenableWorker.Result.success(), run(Sources(main, exchange), 0))
        assertEquals(listOf(setOf("bitcoin", "ethereum")), main.asked)
        assertTrue(exchange.asked.isEmpty())
        // 0.5 × 70 000 + 2 × 2 400; bitcoin was 56 000 a day ago (+7 000), ether 3 000 (−1 200).
        assertEquals(Formats.money(39800.0), widget(R.id.widget_value))
        assertTrue(widget(R.id.widget_change), widget(R.id.widget_change).contains(Formats.signedMoney(5800.0)))
    }

    /**
     * What the portfolio's exchanges hold is not read again in the background: fresh prices value the coins anew,
     * and the exchanges' sum is added as the app left it. The day's move is the coins' own.
     */
    @Test fun whatTheExchangesHoldStaysAsTheAppLastReadIt() {
        DailySummary.save(app, "uid-1", DailySummary.Counted(coins, mapOf("bitcoin" to 20.0), 1_500.0), false, 1_000L)
        assertEquals(Formats.money(36000.0 + 1_500.0), widget(R.id.widget_value))
        val main = Recording(mapOf("bitcoin" to 70000.0, "ethereum" to 2400.0),
            mapOf("bitcoin" to 25.0, "ethereum" to -20.0))

        assertEquals(ListenableWorker.Result.success(), run(Sources(main, Recording(emptyMap())), 0))

        assertEquals(listOf(setOf("bitcoin", "ethereum")), main.asked)
        assertEquals(Formats.money(39800.0 + 1_500.0), widget(R.id.widget_value))
        assertTrue(widget(R.id.widget_change), widget(R.id.widget_change).contains(Formats.signedMoney(5800.0)))
        assertEquals("Kept for the next refresh", 1_500.0, DailySummary.exchanges(app), 0.0)
    }

    /** A portfolio of exchanges alone has no coin to price: no source is asked, and its value stays. */
    @Test fun aPortfolioOfExchangesAloneAsksNoPrices() {
        DailySummary.save(app, "uid-1", DailySummary.Counted(emptyList(), emptyMap(), 1_500.0), false, 1_000L)
        val main = Recording(emptyMap(), failure = "not to be asked")
        val exchange = Recording(emptyMap(), failure = "not to be asked")

        assertEquals(ListenableWorker.Result.success(), run(Sources(main, exchange), 0))

        assertTrue(main.asked.isEmpty())
        assertTrue(exchange.asked.isEmpty())
        assertEquals(Formats.money(1_500.0), widget(R.id.widget_value))
        assertEquals(noMove, widget(R.id.widget_change))
    }

    @Test fun whenTheMainSourceFailsTheExchangesPriceTheWidgetWithoutAMove() {
        val main = Recording(emptyMap(), failure = "price proxy: HTTP 503")
        val exchange = Recording(mapOf("bitcoin" to 70000.0, "ethereum" to 2400.0))
        assertEquals(ListenableWorker.Result.success(), run(Sources(main, exchange), 0))
        assertEquals(listOf(setOf("bitcoin", "ethereum")), exchange.asked)
        assertEquals(Formats.money(39800.0), widget(R.id.widget_value))
        // An exchange gives no 24-hour move, and yesterday's move is not today's.
        assertEquals(noMove, widget(R.id.widget_change))
    }

    @Test fun aCoinLeftWithoutAPriceIsTriedAgainThenTheRestKeepTheirStoredPrice() {
        val main = Recording(emptyMap(), failure = "price proxy: HTTP 503")
        val exchange = Recording(mapOf("bitcoin" to 70000.0))
        assertEquals(ListenableWorker.Result.retry(), run(Sources(main, exchange), 0))
        assertEquals(ListenableWorker.Result.retry(), run(Sources(main, exchange), 1))
        assertEquals(Formats.money(36000.0), widget(R.id.widget_value))
        assertEquals(ListenableWorker.Result.success(), run(Sources(main, exchange), 2))
        // 0.5 × 70 000 + 2 × 3 000 (ether's stored price).
        assertEquals(Formats.money(41000.0), widget(R.id.widget_value))
        assertEquals(noMove, widget(R.id.widget_change))
    }

    @Test fun withNoAnswerTheStoredPricesAndMoveStay() {
        val main = Recording(emptyMap(), failure = "offline")
        val exchange = Recording(emptyMap(), failure = "offline")
        assertEquals(ListenableWorker.Result.retry(), run(Sources(main, exchange), 0))
        assertEquals(ListenableWorker.Result.success(), run(Sources(main, exchange), 2))
        assertEquals(Formats.money(36000.0), widget(R.id.widget_value))
        assertTrue(widget(R.id.widget_change), widget(R.id.widget_change).contains(Formats.signedMoney(5000.0)))
    }
}
