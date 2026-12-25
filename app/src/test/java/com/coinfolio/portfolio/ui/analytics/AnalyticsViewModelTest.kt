package com.coinfolio.portfolio.ui.analytics

import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Benchmark
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The analytics tab's figures and choices, without the activity. */
class AnalyticsViewModelTest {
    private val assets = Assets { id ->
        when (id) {
            "bitcoin" -> Portfolio.Asset("bitcoin", "BTC", "Bitcoin", "₿")
            "ethereum" -> Portfolio.Asset("ethereum", "ETH", "Ethereum", "Ξ")
            else -> Portfolio.Asset(id, id.uppercase(), id, "•")
        }
    }

    private fun buy(id: String, coin: String, quantity: Double, price: Double, invested: Double) =
        Portfolio.Purchase(id, coin, quantity, price, "2026-01-10", invested)

    private fun coin(id: String, invested: Double, profit: Double?, percent: Double?, value: Double? = null) =
        AnalyticsCoin(id, id.uppercase(), id, "•", invested, value, profit, percent, null, null)

    @Test fun stateCarriesTheSnapshotTotals() {
        // 0.5 BTC for $20 000 now $30 000; 2 ETH for $8 000 now $6 000.
        val holdings = Portfolio.holdings(listOf(
            buy("b", "bitcoin", .5, 40000.0, 20000.0),
            buy("e", "ethereum", 2.0, 4000.0, 8000.0),
        ))
        val snapshot = PortfolioAnalytics.calculate(holdings, mapOf("bitcoin" to 60000.0, "ethereum" to 3000.0), null)
        val s = AnalyticsViewModel.state(snapshot, assets, false, 12.5)
        assertEquals(28000.0, s.invested, 1e-9)
        assertEquals(36000.0, s.value!!, 1e-9)
        assertEquals(8000.0, s.profit!!, 1e-9)
        assertEquals(100 * 8000.0 / 28000.0, s.profitPercent!!, 1e-9)
        assertEquals(12.5, s.portfolioReturn!!, 0.0)
        val btc = s.coins.first { it.id == "bitcoin" }
        assertEquals("BTC", btc.symbol)
        assertEquals(10000.0, btc.profit!!, 1e-9)
        assertEquals(50.0, btc.profitPercent!!, 1e-9)
        assertEquals(100 * 30000.0 / 36000.0, btc.share!!, 1e-9)
        assertEquals(emptyList<String>(), s.missing)
        assertEquals("every record at the rate of its day", 0, s.atTodaysRate)
        assertEquals(3, AnalyticsViewModel.state(snapshot, assets, false, 12.5, 3).atTodaysRate)
    }

    /**
     * What the same money would have made in the coins compared with is the page's while the portfolio's own result
     * is known: value and money taken out less money put in. With a coin's price missing there is no result, and
     * nothing to set beside it.
     */
    @Test fun theResultIsComparedOnlyWhileItIsKnown() {
        val holdings = Portfolio.holdings(listOf(
            buy("b", "bitcoin", .5, 40000.0, 20000.0),
            buy("s", "solana", 10.0, 100.0, 1000.0),
        ))
        val compared = listOf(
            Benchmark("bitcoin", 31500.0, 21000.0, 0.0, false),
            Benchmark("ethereum", 12000.0, 21000.0, 4000.0, true),
        )
        val quotes = mapOf("bitcoin" to 60000.0, "solana" to 150.0)
        val known = PortfolioAnalytics.calculate(holdings, quotes, null)
        assertEquals(
            listOf(AnalyticsBenchmark("bitcoin", 10500.0, false), AnalyticsBenchmark("ethereum", -5000.0, true)),
            AnalyticsViewModel.state(known, assets, false, null, 0, compared).benchmarks,
        )
        assertEquals(emptyList<AnalyticsBenchmark>(), AnalyticsViewModel.state(known, assets, false, null).benchmarks)
        val unknown = PortfolioAnalytics.calculate(holdings, quotes - "solana", null)
        assertEquals(
            emptyList<AnalyticsBenchmark>(),
            AnalyticsViewModel.state(unknown, assets, false, null, 0, compared).benchmarks,
        )
    }

    /** The places go to the page as they are counted, and not while a coin recorded has no price. */
    @Test fun thePlacesAreShownOnlyWhileTheValueIsKnown() {
        val holdings = Portfolio.holdings(listOf(
            buy("b", "bitcoin", .5, 40000.0, 20000.0),
            buy("s", "solana", 10.0, 100.0, 1000.0),
        ))
        val places = listOf(AnalyticsPlace(null, 31_500.0, 75.9036), AnalyticsPlace("Binance", 10_000.0, 24.0964))
        val quotes = mapOf("bitcoin" to 60000.0, "solana" to 150.0)
        val known = PortfolioAnalytics.calculate(holdings, quotes, null)
        assertEquals(places, AnalyticsViewModel.state(known, assets, false, null, places = places).places)
        assertEquals(emptyList<AnalyticsPlace>(), AnalyticsViewModel.state(known, assets, false, null).places)
        val unknown = PortfolioAnalytics.calculate(holdings, quotes - "solana", null)
        assertEquals(
            emptyList<AnalyticsPlace>(),
            AnalyticsViewModel.state(unknown, assets, false, null, places = places).places,
        )
    }

    /**
     * What each month added to the result is the page's while that result is known: with a coin's price missing
     * the months would sum to a result the page does not show, so none is shown.
     */
    @Test fun theMonthsAreShownOnlyWhileTheResultIsKnown() {
        val holdings = Portfolio.holdings(listOf(
            buy("b", "bitcoin", .5, 40000.0, 20000.0),
            buy("s", "solana", 10.0, 100.0, 1000.0),
        ))
        val months = listOf(MonthProfit(2025, 12, 4000.0, false), MonthProfit(2026, 1, 6500.0, true))
        val quotes = mapOf("bitcoin" to 60000.0, "solana" to 150.0)
        val known = PortfolioAnalytics.calculate(holdings, quotes, null)
        assertEquals(months, AnalyticsViewModel.state(known, assets, false, null, months = months).months)
        assertEquals(emptyList<MonthProfit>(), AnalyticsViewModel.state(known, assets, false, null).months)
        val unknown = PortfolioAnalytics.calculate(holdings, quotes - "solana", null)
        assertEquals(
            emptyList<MonthProfit>(),
            AnalyticsViewModel.state(unknown, assets, false, null, months = months).months,
        )
    }

    @Test fun missingQuoteLeavesNoTotalAndNamesTheCoin() {
        val holdings = Portfolio.holdings(listOf(
            buy("b", "bitcoin", .5, 40000.0, 20000.0),
            buy("s", "solana", 10.0, 100.0, 1000.0),
        ))
        val snapshot = PortfolioAnalytics.calculate(holdings, mapOf("bitcoin" to 60000.0), null)
        val s = AnalyticsViewModel.state(snapshot, assets, true, null)
        assertNull(s.value)
        assertNull(s.profit)
        assertEquals(listOf("SOLANA"), s.missing)
        assertEquals(true, s.hidden)
    }

    @Test fun extremesCompareByPercentOrMoney() {
        // Small coin with the best percent, big coin with the best money.
        val coins = listOf(coin("a", 100.0, 80.0, 80.0), coin("b", 10000.0, 2000.0, 20.0),
            coin("c", 1000.0, -300.0, -30.0), coin("d", 0.0, 5.0, null))
        assertEquals("a" to "c", AnalyticsViewModel.extremes(coins, false)!!.let { it.first.id to it.second.id })
        assertEquals("b" to "c", AnalyticsViewModel.extremes(coins, true)!!.let { it.first.id to it.second.id })
        assertNull(AnalyticsViewModel.extremes(coins.take(1), false))
    }

    @Test fun contributionShowsBiggestLosersAndWinnersUntilOpened() {
        val coins = (1..8).map { coin("c$it", 100.0, (it - 4) * 10.0, (it - 4) * 10.0) } + coin("x", 100.0, null, null)
        val valued = AnalyticsViewModel.byContribution(coins, false)
        assertEquals(8, valued.size)
        assertEquals("c1", valued.first().id)
        assertEquals(listOf("c1", "c2", "c3", "c6", "c7", "c8"),
            AnalyticsViewModel.shownContribution(valued, false).map { it.id })
        assertEquals(8, AnalyticsViewModel.shownContribution(valued, true).size)
        assertEquals(5, AnalyticsViewModel.shownContribution(valued.take(5), false).size)
    }

    @Test fun tableOrderKeepsUnknownFiguresLast() {
        val coins = listOf(coin("a", 100.0, 5.0, 5.0, 105.0), coin("b", 300.0, null, null, null),
            coin("c", 200.0, -10.0, -5.0, 190.0))
        assertEquals(listOf("a", "c", "b"), AnalyticsViewModel.sorted(coins, 0, false).map { it.id })
        assertEquals(listOf("c", "a", "b"), AnalyticsViewModel.sorted(coins, 0, true).map { it.id })
        assertEquals(listOf("b", "c", "a"), AnalyticsViewModel.sorted(coins, 3, false).map { it.id })
    }

    @Test fun choicesSurviveProcessDeathAndResetOnAccountSwitch() {
        val saved = SavedStateHandle()
        val first = AnalyticsViewModel(saved)
        first.sort = 2
        first.sortAscending = true
        first.investedMode = true
        first.selectedSlice = "bitcoin"
        first.contributionPercent = true
        val again = AnalyticsViewModel(saved)
        assertEquals(2, again.sort)
        assertEquals(true, again.sortAscending)
        assertEquals(true, again.investedMode)
        assertEquals("bitcoin", again.selectedSlice)
        assertEquals(true, again.contributionPercent)
        again.reset()
        val fresh = AnalyticsViewModel(saved)
        assertEquals(0, fresh.sort)
        assertEquals(false, fresh.investedMode)
        assertNull(fresh.selectedSlice)
    }
}
