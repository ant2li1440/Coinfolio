package com.coinfolio.portfolio.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Если бы всё было в Bitcoin»: the same money on the same days in one coin alone, worked by hand. Today is 1 March
 * 2025, 12:30 UTC. Bitcoin closed at $20 000 on 10 January, $25 000 on 20 January, $35 000 on 5 February and
 * $30 000 on 20 February, and is $40 000 now.
 */
class BenchmarkGoldenTest {
    private val today = LocalDate.parse("2025-03-01")
    private val now = today.toEpochDay() * PerformanceSeries.DAY_MS + 12 * PerformanceSeries.HOUR_MS + 30 * 60_000L
    private val closes = mapOf(
        "2025-01-10" to 20_000.0, "2025-01-20" to 25_000.0, "2025-02-05" to 35_000.0, "2025-02-20" to 30_000.0,
    )
    private val current = 40_000.0

    private fun buy(coin: String, money: Double, date: String) =
        Portfolio.Purchase("p-$coin-$date", coin, 1.0, money, date, money)

    private fun sell(coin: String, money: Double, date: String) =
        Portfolio.BalanceOperation.sale("s-$coin-$date", coin, 0.5, money * 2, money, date, "")

    private fun bitcoin(
        purchases: List<Portfolio.Purchase>,
        operations: List<Portfolio.BalanceOperation> = emptyList(),
    ) = Benchmarks.of(Benchmarks.BITCOIN, purchases, operations, closes, current, today)

    private fun assertMoney(expected: Double, actual: Double) = assertEquals(expected, actual, CENT)

    /** $1 000 on 10 January buys 0.05 BTC, worth $2 000 now: $1 000 more than was put in. */
    @Test fun aPurchaseBuysTheCoinForTheSameMoneyAtItsDaysClose() {
        val alone = bitcoin(listOf(buy("solana", 1_000.0, "2025-01-10")))!!
        assertEquals(Benchmarks.BITCOIN, alone.coin)
        assertMoney(2_000.0, alone.value)
        assertMoney(1_000.0, alone.paid)
        assertMoney(0.0, alone.taken)
        assertMoney(1_000.0, alone.result)
        assertFalse(alone.estimated)
    }

    /**
     * $1 000 on 10 January (0.05 BTC) and $500 on 20 January (0.02 BTC) are 0.07 BTC. A sale that brought $700 on
     * 5 February sells 0.02 BTC, and 0.05 BTC is left, worth $2 000 now: 2 000 + 700 − 1 500 = $1 200.
     */
    @Test fun aSaleSellsTheCoinForTheSameMoneyOnItsDay() {
        val purchases = listOf(buy("solana", 1_000.0, "2025-01-10"), buy("cardano", 500.0, "2025-01-20"))
        val alone = bitcoin(purchases, listOf(sell("solana", 700.0, "2025-02-05")))!!
        assertMoney(2_000.0, alone.value)
        assertMoney(1_500.0, alone.paid)
        assertMoney(700.0, alone.taken)
        assertMoney(1_200.0, alone.result)
    }

    /**
     * $1 000 on 10 January is 0.05 BTC, worth $1 250 on 20 January. A sale that brought $5 000 that day sells all of
     * it: $1 250 is taken, not $5 000. $300 on 20 February buys 0.01 BTC, worth $400 now: 400 + 1 250 − 1 300 = $350.
     */
    @Test fun noMoreIsSoldThanTheCoinAloneWouldHaveBeen() {
        val purchases = listOf(buy("solana", 1_000.0, "2025-01-10"), buy("solana", 300.0, "2025-02-20"))
        val alone = bitcoin(purchases, listOf(sell("solana", 5_000.0, "2025-01-20")))!!
        assertMoney(400.0, alone.value)
        assertMoney(1_300.0, alone.paid)
        assertMoney(1_250.0, alone.taken)
        assertMoney(350.0, alone.result)
    }

    /**
     * $1 000 of one coin bought on 10 January and $800 of it exchanged for another that same day are a purchase of
     * $1 000, a sale that brought $800 and a purchase of $800 on one day. The coin alone is bought first, whichever
     * was recorded first: 0.09 BTC, of which 0.04 is sold. 0.05 BTC is left, $2 000 now, and 2 000 + 800 − 1 800 =
     * $1 000 as without the exchange. Sold first, there would have been nothing to sell.
     */
    @Test fun aDaysPurchasesComeBeforeItsSales() {
        val purchases = listOf(buy("cardano", 800.0, "2025-01-10"), buy("solana", 1_000.0, "2025-01-10"))
        val alone = bitcoin(purchases, listOf(sell("solana", 800.0, "2025-01-10")))!!
        assertMoney(2_000.0, alone.value)
        assertMoney(1_800.0, alone.paid)
        assertMoney(800.0, alone.taken)
        assertMoney(1_000.0, alone.result)
    }

    /** Coins received, written off or corrected move no money: the coin alone is as without them. */
    @Test fun onlyPurchasesAndSalesMoveMoney() {
        val operations = listOf(
            Portfolio.BalanceOperation.income("i", "solana", 2.0, 150.0, 300.0, "2025-01-20", ""),
            Portfolio.BalanceOperation("f", "solana", Portfolio.FEE, -0.1, "2025-01-20", ""),
            Portfolio.BalanceOperation("c", "solana", Portfolio.ADJUSTMENT, 1.0, "2025-02-05", ""),
        )
        val alone = bitcoin(listOf(buy("solana", 1_000.0, "2025-01-10")), operations)!!
        assertMoney(2_000.0, alone.value)
        assertMoney(1_000.0, alone.paid)
        assertMoney(0.0, alone.taken)
    }

    /**
     * A day without a close takes the close before it, for 7 days at most, and says so: $1 000 on 13 January buys
     * at the $20 000 of 10 January. On 18 January that close is 8 days old: there is nothing to compare with.
     */
    @Test fun aCloseIsCarriedForAWeekAndNoLonger() {
        val carried = bitcoin(listOf(buy("solana", 1_000.0, "2025-01-13")))!!
        assertMoney(2_000.0, carried.value)
        assertTrue(carried.estimated)
        assertNull(bitcoin(listOf(buy("solana", 1_000.0, "2025-01-18"))))
        val purchases = listOf(buy("solana", 1_000.0, "2025-01-10"))
        assertNull(Benchmarks.of(Benchmarks.BITCOIN, purchases, emptyList(), null, current, today))
    }

    /** Money of today buys at the price now ($400 is 0.01 BTC, worth $400); money of tomorrow is not counted yet. */
    @Test fun todaysMoneyTakesThePriceNowAndLaterMoneyIsNotCounted() {
        val alone = bitcoin(listOf(buy("solana", 400.0, "2025-03-01"), buy("solana", 900.0, "2025-03-02")))!!
        assertMoney(400.0, alone.value)
        assertMoney(400.0, alone.paid)
        assertMoney(0.0, alone.result)
    }

    /** Without a purchase there is no money to compare: nothing recorded, or coins received alone. */
    @Test fun withoutAPurchaseThereIsNothingToCompare() {
        assertNull(bitcoin(emptyList()))
        val income = Portfolio.BalanceOperation.income("i", "solana", 2.0, 150.0, 300.0, "2025-01-20", "")
        assertNull(bitcoin(emptyList(), listOf(income)))
    }

    /**
     * Bitcoin itself, bought and sold at the closes of its days, is its own comparison to the cent: 0.05 BTC for
     * $1 000 on 10 January and 0.02 BTC for $500 on 20 January, 0.02 BTC sold for $700 on 5 February. What is held is
     * worth the same, and the result is the one PortfolioAnalytics counts for the portfolio.
     */
    @Test fun aPortfolioOfTheCoinAloneIsItsOwnComparison() {
        val purchases = listOf(
            Portfolio.Purchase("a", "bitcoin", 0.05, 20_000.0, "2025-01-10", 1_000.0),
            Portfolio.Purchase("b", "bitcoin", 0.02, 25_000.0, "2025-01-20", 500.0),
        )
        val sale = Portfolio.BalanceOperation.sale("s", "bitcoin", 0.02, 35_000.0, 700.0, "2025-02-05", "")
        val operations = listOf(sale)
        val alone = bitcoin(purchases, operations)!!
        val holdings = Portfolio.holdings(purchases, operations)
        val own = PortfolioAnalytics.calculate(holdings, mapOf("bitcoin" to current), emptyMap())
        assertMoney(own.totalValue, alone.value)
        assertMoney(own.totalProfit, alone.result)
        assertMoney(1_200.0, alone.result)
    }

    /**
     * In euros the money and the closes are counted at the rates of their days (DisplayLedger, DisplaySeries), in
     * dollars at today's rate of 0.96: $1 000 of 10 January, when a dollar was 0.90 euro, is €900, which bought
     * 0.05 BTC at €18 000. It is worth €1 920 now (0.05 × 40 000 × 0.96): €1 020 more, where dollars say $1 000.
     * Ethereum has no closes here and is left out.
     */
    @Test fun theDisplayCurrencyCountsTheMoneyAndTheClosesAtTheRatesOfTheirDays() {
        val rate = 0.96
        val euros = DisplayLedger.DayRates { day -> if (day.toString() == "2025-01-10") 0.90 else null }
        val display = DisplayLedger.Display("EUR", rate, today, euros)
        val purchases = listOf(buy("solana", 1_000.0, "2025-01-10"))
        val daily = mapOf("bitcoin" to closes)
        val live = mapOf("bitcoin" to current)
        val shown = Benchmarks.of(purchases, emptyList(), daily, null, live, now, now, display)
        assertEquals(listOf(Benchmarks.BITCOIN), shown.map { it.coin })
        assertMoney(900.0, shown[0].paid * rate)
        assertMoney(1_920.0, shown[0].value * rate)
        assertMoney(1_020.0, shown[0].result * rate)
        assertFalse(shown[0].estimated)
        val dollars = DisplayLedger.Display("USD", null, today) { null }
        assertMoney(1_000.0, Benchmarks.of(purchases, emptyList(), daily, null, live, now, now, dollars)[0].result)
    }

    /**
     * Without a quote of now the coin is worth its last close, carried, and the comparison says it is estimated:
     * 0.05 BTC at the $39 000 of 28 February is $1 950. Without any price of now the coin is left out.
     */
    @Test fun withoutAFreshQuoteTheLastCloseStandsForNow() {
        val dollars = DisplayLedger.Display("USD", null, today) { null }
        val purchases = listOf(buy("solana", 1_000.0, "2025-01-10"))
        val daily = mapOf("bitcoin" to closes + ("2025-02-28" to 39_000.0))
        val shown = Benchmarks.of(purchases, emptyList(), daily, null, emptyMap(), 0, now, dollars)
        assertMoney(1_950.0, shown.single().value)
        assertTrue(shown.single().estimated)
        val stale = mapOf("bitcoin" to closes)
        assertTrue(Benchmarks.of(purchases, emptyList(), stale, null, null, 0, now, dollars).isEmpty())
    }

    /**
     * The coins compared with are asked for from the first second anything was recorded: Bitcoin, held since later,
     * is asked for from then too, and Ethereum is added. With nothing recorded nothing is asked for.
     */
    @Test fun theCoinsComparedWithAreAskedForFromTheFirstRecord() {
        val starts = linkedMapOf("solana" to 1_000L, "bitcoin" to 5_000L)
        Benchmarks.addTo(starts)
        assertEquals(mapOf("solana" to 1_000L, "bitcoin" to 1_000L, "ethereum" to 1_000L), starts)
        val earlier = linkedMapOf("ethereum" to 200L, "solana" to 1_000L)
        Benchmarks.addTo(earlier)
        assertEquals(mapOf("ethereum" to 200L, "solana" to 1_000L, "bitcoin" to 200L), earlier)
        val none = LinkedHashMap<String, Long>()
        Benchmarks.addTo(none)
        assertTrue(none.isEmpty())
    }

    private companion object {
        const val CENT = 0.005
    }
}
