package com.coinfolio.portfolio.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Realised gains for a report, to the cent, counted by hand: the coins a sale takes by FIFO, LIFO or the average
 * cost; a swap as a sale at its saved value; income at its value on the day; fees and write-offs as the app counts
 * them (the cost stays with the coins left); and the average method equal to the app's own realised result.
 */
class RealizedGainsTest {
    private val cent = 0.005

    private fun buy(id: String, coin: String, quantity: Double, invested: Double, date: String) =
        Portfolio.Purchase(id, coin, quantity, invested / quantity, date, invested)

    private fun sell(id: String, coin: String, quantity: Double, proceeds: Double, date: String) =
        Portfolio.BalanceOperation.sale(id, coin, quantity, proceeds / quantity, proceeds, date, "")

    /** Bitcoin: 1 at 20 000 in 2023, 1 at 30 000; 1.5 sold for 75 000 in 2024, the last 0.5 for 20 000 in 2025. */
    private val bitcoin = listOf(
        buy("p1", "bitcoin", 1.0, 20_000.0, "2023-01-10"),
        buy("p2", "bitcoin", 1.0, 30_000.0, "2023-06-01"),
    )
    private val bitcoinSales = listOf(
        sell("s1", "bitcoin", 1.5, 75_000.0, "2024-03-01"),
        sell("s2", "bitcoin", 0.5, 20_000.0, "2025-02-01"),
    )

    private fun gains(method: CostMethod) = RealizedGains.count(bitcoin, bitcoinSales, method)

    private fun costs(report: RealizedGains) = report.sales.map { it.cost }

    private fun assertMoney(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, cent) }
    }

    @Test fun fifoTakesTheOldestCoinsFirst() {
        val report = gains(CostMethod.FIFO)
        // 1 at 20 000 and half of the second (15 000); then the other half (15 000).
        assertMoney(listOf(35_000.0, 15_000.0), costs(report))
        assertMoney(listOf(40_000.0, 5_000.0), report.sales.map { it.gain })
    }

    @Test fun lifoTakesTheNewestCoinsFirst() {
        val report = gains(CostMethod.LIFO)
        // 1 at 30 000 and half of the first (10 000); then the other half (10 000).
        assertMoney(listOf(40_000.0, 10_000.0), costs(report))
        assertMoney(listOf(35_000.0, 10_000.0), report.sales.map { it.gain })
    }

    @Test fun averageTakesAShareOfAllCoinsAtTheirAverageCost() {
        val report = gains(CostMethod.AVERAGE)
        // 25 000 a coin.
        assertMoney(listOf(37_500.0, 12_500.0), costs(report))
        assertMoney(listOf(37_500.0, 7_500.0), report.sales.map { it.gain })
    }

    @Test fun onceEverythingIsSoldEveryMethodGainsTheSame() {
        for (method in CostMethod.values()) {
            val report = gains(method)
            assertMoney(listOf(95_000.0, 50_000.0, 45_000.0), listOf(report.proceeds, report.cost, report.gain))
        }
    }

    @Test fun aYearHoldsItsOwnSalesWithTheCostTheirCoinsHadBefore() {
        assertMoney(
            listOf(40_000.0, 35_000.0, 37_500.0),
            CostMethod.values().map { gains(it).inYear(2024).gain },
        )
        val year = gains(CostMethod.FIFO).inYear(2025)
        assertEquals(listOf("s2"), year.sales.map { it.id })
        assertMoney(listOf(20_000.0, 15_000.0, 5_000.0), listOf(year.proceeds, year.cost, year.gain))
        assertEquals(emptyList<String>(), gains(CostMethod.FIFO).inYear(2023).sales.map { it.id })
    }

    @Test fun eachSaleSaysWhatWasSoldWhenAndForHowMuch() {
        val sale = gains(CostMethod.FIFO).sales.first()
        assertEquals(listOf("s1", "bitcoin", "2024-03-01"), listOf(sale.id, sale.coin, sale.date))
        assertMoney(listOf(1.5, 75_000.0), listOf(sale.quantity, sale.proceeds))
    }

    /** 10 ether for 20 000; 4 swapped for 100 SOL at a value of 12 000; 50 SOL sold for 9 000. */
    @Test fun aSwapIsASaleOfTheCoinGivenAtItsSavedValue() {
        val purchases = listOf(
            buy("e", "ethereum", 10.0, 20_000.0, "2024-01-05"),
            buy("swap_1", "solana", 100.0, 12_000.0, "2024-05-01"),
        )
        val operations = listOf(
            sell("swap_1", "ethereum", 4.0, 12_000.0, "2024-05-01"),
            sell("s", "solana", 50.0, 9_000.0, "2024-09-01"),
        )
        for (method in CostMethod.values()) {
            val report = RealizedGains.count(purchases, operations, method)
            assertEquals(listOf("ethereum", "solana"), report.sales.map { it.coin })
            assertMoney(listOf(8_000.0, 6_000.0), costs(report))
            assertMoney(listOf(4_000.0, 3_000.0), report.sales.map { it.gain })
            assertMoney(listOf(21_000.0, 14_000.0, 7_000.0), listOf(report.proceeds, report.cost, report.gain))
        }
    }

    /**
     * 2 BTC for 20 000; 0.1 BTC as income worth 3 000; 0.1 BTC paid as a fee; 1 BTC sold for 40 000. The fee leaves
     * both lots in proportion (to 40/21 and 2/21 BTC) and their cost stays.
     */
    @Test fun incomeIsALotAndItsOwnLineAndAFeeKeepsTheCostWithTheCoinsLeft() {
        val purchases = listOf(buy("p", "bitcoin", 2.0, 20_000.0, "2024-01-01"))
        val operations = listOf(
            Portfolio.BalanceOperation.income("i", "bitcoin", 0.1, 30_000.0, 3_000.0, "2024-02-01", ""),
            Portfolio.BalanceOperation("f", "bitcoin", Portfolio.FEE, -0.1, "2024-03-01", ""),
            sell("s", "bitcoin", 1.0, 40_000.0, "2024-04-01"),
        )
        val fifo = RealizedGains.count(purchases, operations, CostMethod.FIFO)
        val lifo = RealizedGains.count(purchases, operations, CostMethod.LIFO)
        val average = RealizedGains.count(purchases, operations, CostMethod.AVERAGE)

        // FIFO: 1 of the 40/21 BTC bought: 20 000 × 21/40. LIFO: the income lot (3 000) and 19/40 of the rest.
        // Average: half of 2 BTC that cost 23 000 in all.
        assertMoney(listOf(10_500.0, 12_500.0, 11_500.0), listOf(fifo, lifo, average).map { it.cost })
        assertMoney(listOf(29_500.0, 27_500.0, 28_500.0), listOf(fifo, lifo, average).map { it.gain })
        for (report in listOf(fifo, lifo, average)) {
            assertEquals(listOf("i"), report.incomes.map { it.id })
            val income = report.incomes.single()
            assertEquals(listOf("bitcoin", "2024-02-01"), listOf(income.coin, income.date))
            assertMoney(listOf(0.1, 3_000.0, 3_000.0), listOf(income.quantity, income.value, report.income))
            assertEquals(0.0, report.inYear(2023).income, 0.0)
        }
    }

    /** 1 ether for 2 000; 1 more added by an adjustment, costing nothing; 1 sold for 3 000. */
    @Test fun coinsAddedByAnAdjustmentCostNothing() {
        val purchases = listOf(buy("p", "ethereum", 1.0, 2_000.0, "2024-01-01"))
        val operations = listOf(
            Portfolio.BalanceOperation("a", "ethereum", Portfolio.ADJUSTMENT, 1.0, "2024-02-01", ""),
            sell("s", "ethereum", 1.0, 3_000.0, "2024-03-01"),
        )
        assertMoney(
            listOf(1_000.0, 3_000.0, 2_000.0),
            CostMethod.values().map { RealizedGains.count(purchases, operations, it).gain },
        )
    }

    /** 2 ether for 4 000; 1 written off by an adjustment; the other sold for 3 000 takes the whole 4 000. */
    @Test fun coinsWrittenOffLeaveTheirCostWithTheCoinsLeft() {
        val purchases = listOf(buy("p", "ethereum", 2.0, 4_000.0, "2024-01-01"))
        val operations = listOf(
            Portfolio.BalanceOperation("a", "ethereum", Portfolio.ADJUSTMENT, -1.0, "2024-02-01", ""),
            sell("s", "ethereum", 1.0, 3_000.0, "2024-03-01"),
        )
        for (method in CostMethod.values()) {
            assertEquals(-1_000.0, RealizedGains.count(purchases, operations, method).gain, cent)
        }
    }

    /** On one day the purchase comes before the sale, whatever order they were saved in. */
    @Test fun aPurchaseComesBeforeASaleOfTheSameDay() {
        val operations = listOf(sell("s", "bitcoin", 1.0, 12_000.0, "2024-01-01"))
        val purchases = listOf(buy("p", "bitcoin", 1.0, 10_000.0, "2024-01-01"))
        for (method in CostMethod.values()) {
            assertEquals(2_000.0, RealizedGains.count(purchases, operations, method).gain, cent)
        }
    }

    /**
     * 1 BTC for 10 000, 1 for 20 000; on one day 1 sold for 30 000 and 0.5 written off, saved in that order. The
     * write-off comes first: LIFO then takes the 0.75 BTC left of the newer lot (20 000) and a third of the older
     * (10 000 / 3).
     */
    @Test fun aWriteOffComesBeforeASaleOfTheSameDay() {
        val purchases = listOf(
            buy("p1", "bitcoin", 1.0, 10_000.0, "2024-01-01"),
            buy("p2", "bitcoin", 1.0, 20_000.0, "2024-02-01"),
        )
        val operations = listOf(
            sell("s", "bitcoin", 1.0, 30_000.0, "2024-03-01"),
            Portfolio.BalanceOperation("a", "bitcoin", Portfolio.ADJUSTMENT, -0.5, "2024-03-01", ""),
        )
        assertEquals(
            30_000.0 - 20_000.0 - 10_000.0 / 3,
            RealizedGains.count(purchases, operations, CostMethod.LIFO).gain,
            cent,
        )
    }

    /** The average method's gains and the income add up to the realised result the app shows, coin by coin. */
    @Test fun theAverageMethodIsTheAppsOwnRealisedResult() {
        val purchases = bitcoin + listOf(
            buy("e", "ethereum", 10.0, 20_000.0, "2024-01-05"),
            buy("swap_1", "solana", 100.0, 12_000.0, "2024-05-01"),
        )
        val operations = bitcoinSales + listOf(
            sell("swap_1", "ethereum", 4.0, 12_000.0, "2024-05-01"),
            Portfolio.BalanceOperation.income("i", "solana", 5.0, 120.0, 600.0, "2024-06-01", ""),
            Portfolio.BalanceOperation("f", "solana", Portfolio.FEE, -1.0, "2024-07-01", ""),
            sell("s", "solana", 50.0, 9_000.0, "2024-09-01"),
        )
        val report = RealizedGains.count(purchases, operations, CostMethod.AVERAGE)
        for (holding in Portfolio.holdings(purchases, operations)) {
            val coin = holding.coin
            val gains = report.sales.filter { it.coin == coin }.sumOf { it.gain }
            val income = report.incomes.filter { it.coin == coin }.sumOf { it.value }
            assertEquals(coin, holding.realized, gains + income, 1e-6)
        }
    }
}
