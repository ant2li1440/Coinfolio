package com.coinfolio.portfolio.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The records counted in the display currency at the rates of their days, worked by hand in euros. Today is
 * 1 March 2025 and a dollar is 0.96 euro; it was 0.97 on 2 January, 0.98 on 10 January and 0.95 on 3 February.
 * Amounts come out in dollars at today's rate, so a page shows them times 0.96: that product is what is checked.
 */
class DisplayLedgerGoldenTest {
    private val today = LocalDate.parse("2025-03-01")
    private val now = 0.96
    private val euros = DisplayLedger.DayRates { day ->
        mapOf("2025-01-02" to 0.97, "2025-01-10" to 0.98, "2025-02-03" to 0.95)[day.toString()]
    }

    private fun buy(id: String, quantity: Double, price: Double, date: String) =
        Portfolio.Purchase(id, "bitcoin", quantity, price, date, quantity * price)

    private fun sale(quantity: Double, proceeds: Double, date: String) =
        Portfolio.BalanceOperation.sale("s", "bitcoin", quantity, proceeds / quantity, proceeds, date, "")

    private fun shown(
        purchases: List<Portfolio.Purchase>,
        operations: List<Portfolio.BalanceOperation>,
        code: String,
        rate: Double?,
        days: DisplayLedger.DayRates,
    ) = DisplayLedger.of(purchases, operations, DisplayLedger.Display(code, rate, today, days))

    private fun inEuros(purchases: List<Portfolio.Purchase>, operations: List<Portfolio.BalanceOperation> = listOf()) =
        shown(purchases, operations, "EUR", now, euros)

    private fun holding(ledger: DisplayLedger) = Portfolio.holdings(ledger.purchases, ledger.operations).single()

    /**
     * 1 BTC for $90 000 on 2 January is €87 300; 0.5 BTC for $50 000 on 10 January is €49 000. Put in: €136 300.
     * Worth today at $95 000: $142 500, €136 800. Result: €500 (at today's rate alone it would be €2 400).
     */
    @Test fun whatWasPutInIsTheSumOfEachPurchaseAtItsDaysRate() {
        val ledger = inEuros(listOf(buy("a", 1.0, 90_000.0, "2025-01-02"), buy("b", 0.5, 100_000.0, "2025-01-10")))
        val h = holding(ledger)
        assertEquals(136_300.0, h.cost * now, 0.005)
        assertEquals(136_300.0, h.grossCost * now, 0.005)
        val snapshot = PortfolioAnalytics.calculate(listOf(h), mapOf("bitcoin" to 95_000.0), mapOf())
        assertEquals(136_800.0, snapshot.totalValue!! * now, 0.005)
        assertEquals(500.0, snapshot.totalProfit!! * now, 0.005)
        assertEquals(0, ledger.atTodaysRate)
    }

    /**
     * 1 BTC for $10 000 on 2 January (€9 700) and 1 BTC for $20 000 on 10 January (€19 600); 1 BTC sold for $30 000 on
     * 3 February (€28 500). Average cost €14 650 a coin: realised €13 850, €14 650 left in. Worth today at $25 000:
     * €24 000. Result: 24 000 − 14 650 + 13 850 = €23 200.
     */
    @Test fun aSaleTakesItsDaysRateAndTheAverageCostInEuros() {
        val ledger = inEuros(
            listOf(buy("a", 1.0, 10_000.0, "2025-01-02"), buy("b", 1.0, 20_000.0, "2025-01-10")),
            listOf(sale(1.0, 30_000.0, "2025-02-03")),
        )
        val h = holding(ledger)
        assertEquals(1.0, h.quantity, 0.0)
        assertEquals(14_650.0, h.cost * now, 0.005)
        assertEquals(13_850.0, h.realized * now, 0.005)
        assertEquals(29_300.0, h.grossCost * now, 0.005)
        assertEquals(23_200.0, h.totalProfit(25_000.0)!! * now, 0.005)
        val sold = ledger.operations.single()
        assertEquals(28_500.0, sold.proceeds * now, 0.005)
        assertEquals(28_500.0, sold.price * now, 0.005)
        assertEquals(-1.0, sold.quantity, 0.0)
    }

    /** Coins received on 10 January worth $9 500 then: €9 310 put in, as income. */
    @Test fun incomeTakesItsDaysRate() {
        val income = Portfolio.BalanceOperation.income("i", "bitcoin", 0.1, 95_000.0, 9_500.0, "2025-01-10", "")
        val ledger = inEuros(listOf(), listOf(income))
        val shown = ledger.operations.single()
        assertEquals(9_310.0, shown.proceeds * now, 0.005)
        assertEquals(93_100.0, shown.price * now, 0.005)
        assertEquals(0.1, shown.quantity, 0.0)
    }

    /**
     * 2 BTC at €46 000, €92 000 paid on 2 January at 1.08 dollars a euro: $99 360 in the ledger, €92 000 on the page,
     * as paid, and €46 000 a coin.
     */
    @Test fun aPurchasePaidInTheDisplayCurrencyShowsTheAmountPaid() {
        val paid = Portfolio.Purchase("e", "bitcoin", 2.0, "2025-01-02", Deal("EUR", 46_000.0, 92_000.0, 1.08))
        assertEquals(99_360.0, paid.invested, 1e-6)
        val shown = inEuros(listOf(paid)).purchases.single()
        assertEquals(92_000.0, shown.invested * now, 0.005)
        assertEquals(46_000.0, shown.price * now, 0.005)
        assertEquals(2.0, shown.quantity, 0.0)
        val unknownDay = shown(listOf(paid), listOf(), "EUR", now) { null }
        assertEquals(92_000.0, unknownDay.purchases.single().invested * now, 0.005)
        assertEquals(0, unknownDay.atTodaysRate)
    }

    /** The same purchase shown in roubles, 101.5 a dollar on 2 January and 90 today: $99 360 is 10 085 040 ₽. */
    @Test fun aPurchasePaidInAnotherCurrencyTakesItsDollarsAtTheDaysRate() {
        val paid = Portfolio.Purchase("e", "bitcoin", 2.0, "2025-01-02", Deal("EUR", 46_000.0, 92_000.0, 1.08))
        val roubles = shown(listOf(paid), listOf(), "RUB", 90.0) { 101.5 }
        assertEquals(10_085_040.0, roubles.purchases.single().invested * 90.0, 0.005)
        assertEquals(5_042_520.0, roubles.purchases.single().price * 90.0, 0.005)
        assertEquals(0, roubles.atTodaysRate)
    }

    /**
     * 1 BTC for 10 ETH on 3 February, recorded at the market value of $30 000: the sale and the purchase are both
     * €28 500, so the swap moves no money in euros either.
     */
    @Test fun aSwapStaysEvenInTheDisplayCurrency() {
        val ledger = inEuros(
            listOf(buy("a", 1.0, 10_000.0, "2025-01-02"), Portfolio.Purchase("b", "ethereum", 10.0, 3_000.0,
                "2025-02-03", 30_000.0)),
            listOf(sale(1.0, 30_000.0, "2025-02-03")),
        )
        assertEquals(28_500.0, ledger.operations.single().proceeds * now, 0.005)
        assertEquals(28_500.0, ledger.purchases[1].invested * now, 0.005)
        assertEquals(2_850.0, ledger.purchases[1].price * now, 0.005)
        val holdings = Portfolio.holdings(ledger.purchases, ledger.operations).associateBy { it.coin }
        assertEquals(28_500.0 - 9_700.0, holdings.getValue("bitcoin").realized * now, 0.005)
        assertEquals(28_500.0, holdings.getValue("ethereum").cost * now, 0.005)
    }

    @Test fun aDayWithoutAKnownRateTakesTodaysAndIsCounted() {
        val ledger = inEuros(
            listOf(buy("a", 1.0, 10_000.0, "2025-01-02"), buy("b", 1.0, 20_000.0, "2025-01-05")),
            listOf(sale(0.5, 15_000.0, "2025-01-06")),
        )
        assertEquals(2, ledger.atTodaysRate)
        assertEquals(20_000.0, ledger.purchases[1].invested, 0.0)
        assertEquals(15_000.0, ledger.operations.single().proceeds, 0.0)
        assertEquals(9_700.0, ledger.purchases[0].invested * now, 0.005)
    }

    @Test fun aRateThatIsNotAPositiveNumberIsNotKnown() {
        for (bad in listOf(0.0, -0.9, Double.NaN, Double.POSITIVE_INFINITY)) {
            val ledger = shown(listOf(buy("a", 1.0, 10_000.0, "2025-01-02")), listOf(), "EUR", now) {
                bad
            }
            assertEquals("$bad", 1, ledger.atTodaysRate)
            assertEquals("$bad", 10_000.0, ledger.purchases.single().invested, 0.0)
        }
    }

    @Test fun recordsOfTodayAndLaterTakeTodaysRateWithoutBeingCounted() {
        val ledger = shown(
            listOf(buy("a", 1.0, 10_000.0, "2025-03-01"), buy("b", 1.0, 20_000.0, "2025-03-02")),
            listOf(sale(0.5, 15_000.0, "2025-03-01")),
            "EUR", now,
        ) { 0.5 }
        assertEquals(0, ledger.atTodaysRate)
        assertEquals(10_000.0, ledger.purchases[0].invested, 0.0)
        assertEquals(20_000.0, ledger.purchases[1].invested, 0.0)
        assertEquals(15_000.0, ledger.operations.single().proceeds, 0.0)
    }

    @Test fun feesAndAdjustmentsAreOnlyCoins() {
        val fee = Portfolio.BalanceOperation("f", "bitcoin", Portfolio.FEE, -0.01, "2025-01-02", "")
        val adjustment = Portfolio.BalanceOperation("j", "bitcoin", Portfolio.ADJUSTMENT, 0.02, "2025-01-02", "")
        val ledger = inEuros(listOf(), listOf(fee, adjustment))
        assertSame(fee, ledger.operations[0])
        assertSame(adjustment, ledger.operations[1])
        assertEquals(0, ledger.atTodaysRate)
    }

    @Test fun inDollarsOrWithoutTodaysRateTheRecordsAreAsTheyAre() {
        val buys = listOf(buy("a", 1.0, 10_000.0, "2025-01-02"))
        val sales = listOf(sale(0.5, 15_000.0, "2025-02-03"))
        for (ledger in listOf(
            shown(buys, sales, "USD", 1.0, euros),
            shown(buys, sales, "EUR", null, euros),
            shown(buys, sales, "EUR", 0.0, euros),
            shown(buys, sales, "EUR", Double.NaN, euros),
            shown(buys, sales, "EUR", Double.POSITIVE_INFINITY, euros),
        )) {
            assertSame(buys, ledger.purchases)
            assertSame(sales, ledger.operations)
            assertEquals(0, ledger.atTodaysRate)
        }
    }

    /** Dollars give the same holdings as before to the last digit: the golden figures of the ledger stay. */
    @Test fun inDollarsTheHoldingsAreUnchanged() {
        val buys = listOf(buy("a", 1.0, 10_000.0, "2025-01-02"), buy("b", 1.0, 20_000.0, "2025-01-10"))
        val sales = listOf(sale(1.0, 30_000.0, "2025-02-03"))
        val before = Portfolio.holdings(buys, sales).single()
        val after = holding(shown(buys, sales, "USD", 1.0, euros))
        assertEquals(before.cost, after.cost, 0.0)
        assertEquals(before.realized, after.realized, 0.0)
        assertEquals(before.grossCost, after.grossCost, 0.0)
        assertEquals(15_000.0, after.cost, 0.0)
        assertEquals(15_000.0, after.realized, 0.0)
    }

    @Test fun idsCoinsQuantitiesAndDatesStay() {
        val ledger = inEuros(listOf(buy("a", 0.25, 80_000.0, "2025-01-10")), listOf(sale(0.1, 9_000.0, "2025-02-03")))
        val p = ledger.purchases.single()
        assertEquals(listOf("a", "bitcoin", 0.25, "2025-01-10"), listOf(p.id, p.coin, p.quantity, p.date))
        assertEquals(78_400.0, p.price * now, 0.005)
        assertEquals(19_600.0, p.invested * now, 0.005)
        val o = ledger.operations.single()
        assertEquals(listOf("s", "bitcoin", Portfolio.SALE, -0.1, "2025-02-03", ""),
            listOf(o.id, o.coin, o.type, o.quantity, o.date, o.note))
    }

    /** A rate that would carry an amount past the ledger's limits leaves the record at today's rate, counted. */
    @Test fun anAmountPastTheLimitsStaysAtTodaysRate() {
        val huge = buy("a", 2e6, 9e14, "2025-01-02")
        val sold = Portfolio.BalanceOperation.sale("s", "bitcoin", 1e6, 9e14, 9e20, "2025-01-02", "")
        val ledger = shown(listOf(huge), listOf(sold), "EUR", 1.0) { 2.0 }
        assertSame(huge, ledger.purchases.single())
        assertSame(sold, ledger.operations.single())
        assertEquals(2, ledger.atTodaysRate)
        assertEquals(1e6, Portfolio.holdings(ledger.purchases, ledger.operations).single().quantity, 0.0)
    }

    /** An amount that alone would pass the limit, its price staying within it, also stays at today's rate. */
    @Test fun anAmountAlonePastTheLimitStaysAtTodaysRate() {
        val big = Portfolio.Purchase("w", "bitcoin", 1.0, 1_000.0, "2025-01-02", 9e29)
        val ledger = shown(listOf(big), listOf(), "EUR", 1.0) { 2.0 }
        assertSame(big, ledger.purchases.single())
        assertEquals(1, ledger.atTodaysRate)
    }

    /** A price paid in euros that today's rate would carry past the limits stays as recorded, counted. */
    @Test fun aDealPastTheLimitsStaysAsRecorded() {
        val paid = Portfolio.Purchase("e", "bitcoin", 1.0, "2025-01-02", Deal("EUR", 9e14, 9e14, 1.0))
        val ledger = shown(listOf(paid), listOf(), "EUR", 0.5, euros)
        assertSame(paid, ledger.purchases.single())
        assertEquals(1, ledger.atTodaysRate)
    }
}
