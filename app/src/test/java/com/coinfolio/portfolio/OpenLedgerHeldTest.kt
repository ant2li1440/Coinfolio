package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The open portfolio with what its exchanges add to its records: the pages count the stored records and those
 * together, to the cent what the two lists come to as one; what is stored, and every figure of it alone, stays as it
 * was. Here half a bitcoin is stored; an exchange adds 2 ether bought for 4 000, 0.1 bitcoin for 4 500 and a sale of
 * half an ether for 1 200.
 */
class OpenLedgerHeldTest {
    private val quotes = mutableMapOf("bitcoin" to 50_000.0, "ethereum" to 3_000.0)
    private val today = LocalDate.of(2025, 3, 1)
    private var display = DisplayLedger.Display("USD", null, today) { null }
    private val ledger = OpenLedger(object : OpenLedger.Host {
        override fun quotes(): Map<String, Double> = quotes
        override fun ranks(): Map<String, Int> = emptyMap()
        override fun quantity(n: Double) = n.toString()
        override fun text(id: Int, vararg args: Any) = "text $id"
        override fun display(): DisplayLedger.Display = display
    })

    private val ether = Portfolio.Purchase("trade_1", "ethereum", 2.0, 2_000.0, "2025-01-02", 4_000.0)
    private val bitcoin = Portfolio.Purchase("est_1", "bitcoin", 0.1, 45_000.0, "2025-02-01", 4_500.0)
    private val sold =
        Portfolio.BalanceOperation.sale("trade_2", "ethereum", 0.5, 2_400.0, 1_200.0, "2025-02-10", "Binance")

    private fun added(
        purchases: List<Portfolio.Purchase> = listOf(ether, bitcoin),
        prices: Map<String, Double> = emptyMap(),
    ) = HeldRecords(purchases, listOf(sold), setOf("est_1"), mapOf("binance" to setOf("ETH", "BTC")), prices)

    /** What the two lists come to as one, at [prices]. */
    private fun asOne(prices: Map<String, Double> = quotes): PortfolioAnalytics.Snapshot {
        val holdings = Portfolio.holdings(ledger.purchases + listOf(ether, bitcoin), ledger.balanceOperations + sold)
        return PortfolioAnalytics.calculate(holdings, prices, emptyMap())
    }

    init {
        ledger.purchases += Portfolio.Purchase("p1", "bitcoin", 0.5, 40_000.0, "2025-01-01")
    }

    @Test fun withNothingAddedThePagesCountTheStoredListsThemselves() {
        assertSame(ledger.purchases, ledger.countedPurchases())
        assertSame(ledger.balanceOperations, ledger.countedOperations())
        assertSame(ledger.analyticsSnapshot(), ledger.countedSnapshot())
        assertSame(ledger.analyticsSnapshot(), ledger.shownSnapshot())
        assertSame(ledger.shownLedger(), ledger.shownStoredLedger())
        assertTrue(ledger.hasCounted())
        assertSame(HeldRecords.NONE, ledger.held())
        assertFalse("Nothing was added and nothing is", ledger.setHeld(HeldRecords()))
    }

    @Test fun whatTheExchangesAddIsCountedOnThePages() {
        assertTrue(ledger.setHeld(added()))

        assertEquals(listOf("p1", "trade_1", "est_1"), ledger.countedPurchases().map { it.id })
        assertEquals(listOf("trade_2"), ledger.countedOperations().map { it.id })
        val shown = ledger.shownSnapshot()
        // 20 000 stored; 4 500 of bitcoin added, and of the ether's 4 000 the 3 000 left when a quarter was sold.
        assertEquals(27_500.0, shown.invested, 1e-9)
        assertEquals("0.6 bitcoin and 1.5 ether", 0.6 * 50_000 + 1.5 * 3_000, shown.totalValue!!, 1e-9)
        val one = asOne()
        assertEquals(one.invested, shown.invested, 1e-9)
        assertEquals(one.totalValue!!, shown.totalValue!!, 1e-9)
        val sale = 1_200.0 - 1_000.0
        assertEquals("What the sale brought is in the result", 34_500.0 - 27_500.0 + sale, shown.totalProfit!!, 1e-9)
        assertEquals(one.totalProfit!!, shown.totalProfit!!, 1e-9)
        assertEquals(one.rows.map { it.coin to it.profit }, shown.rows.map { it.coin to it.profit })
        assertEquals(0.6, ledger.shownHolding("bitcoin")!!.quantity, 1e-12)
        assertEquals(1.5, ledger.shownHolding("ethereum")!!.quantity, 1e-12)
        assertSame(shown, ledger.countedSnapshot())
    }

    @Test fun whatIsStoredAndItsFiguresStayAsTheyWere() {
        val before = ledger.analyticsSnapshot()
        ledger.setHeld(added())

        assertEquals(listOf("p1"), ledger.purchases.map { it.id })
        assertTrue(ledger.balanceOperations.isEmpty())
        assertEquals(before.invested, ledger.analyticsSnapshot().invested, 0.0)
        assertEquals(before.totalValue!!, ledger.analyticsSnapshot().totalValue!!, 0.0)
        assertEquals(0.5, ledger.holding("bitcoin")!!.quantity, 1e-12)
        assertNull("Ether is on the exchange alone", ledger.holding("ethereum"))
        assertEquals(listOf("bitcoin"), ledger.ownAssets().map { it.id })
    }

    @Test fun theSameAddedAgainKeepsTheFiguresAndAnotherDoesNot() {
        ledger.setHeld(added())
        val first = ledger.shownSnapshot()

        assertFalse(ledger.setHeld(added()))
        assertSame(first, ledger.shownSnapshot())

        assertTrue(ledger.setHeld(added(purchases = listOf(ether))))
        assertEquals("Without the bitcoin", 23_000.0, ledger.shownSnapshot().invested, 1e-9)

        assertTrue("Nothing is added any more", ledger.setHeld(HeldRecords.NONE))
        assertSame(ledger.analyticsSnapshot(), ledger.shownSnapshot())
        assertSame(ledger.purchases, ledger.countedPurchases())
    }

    @Test fun aChangeOfTheStoredRecordsIsCountedWithWhatIsAdded() {
        ledger.setHeld(added())
        ledger.shownSnapshot()

        ledger.purchases += Portfolio.Purchase("p2", "bitcoin", 0.25, 44_000.0, "2025-02-20")
        ledger.forgetFigures()

        assertEquals(listOf("p1", "p2", "trade_1", "est_1"), ledger.countedPurchases().map { it.id })
        assertEquals(0.85, ledger.shownHolding("bitcoin")!!.quantity, 1e-12)
        assertEquals(27_500.0 + 11_000.0, ledger.shownSnapshot().invested, 1e-9)
    }

    @Test fun aCoinTheAppHasNoPriceOfIsPricedAsItsExchangeToldAndTheAppsPriceWins() {
        ledger.setHeld(added(prices = mapOf("ethereum" to 2_900.0, "bitcoin" to 1.0)))
        assertEquals("The app's own prices", asOne().totalValue!!, ledger.shownSnapshot().totalValue!!, 1e-9)

        quotes.remove("ethereum")
        ledger.forgetAnalytics()

        val shown = ledger.shownSnapshot()
        assertTrue(shown.complete)
        assertEquals(emptyList<String>(), shown.missingQuotes)
        assertEquals(0.6 * 50_000 + 1.5 * 2_900, shown.totalValue!!, 1e-9)
        assertEquals(1.5 * 2_900, ledger.holdingValue(ledger.shownHolding("ethereum")!!)!!, 1e-9)
    }

    @Test fun inAnotherCurrencyTooTheExchangesPriceStandsInForOneTheAppLacks() {
        ledger.setHeld(added(prices = mapOf("ethereum" to 2_900.0)))
        quotes.remove("ethereum")
        display = DisplayLedger.Display("EUR", 0.9, today) { 0.95 }
        ledger.forgetShown()

        val shown = ledger.shownSnapshot()

        assertTrue(shown.complete)
        assertEquals(0.6 * 50_000 + 1.5 * 2_900, shown.totalValue!!, 1e-9)
        assertEquals(2_900.0, ledger.countedQuotes()["ethereum"]!!, 0.0)
        assertEquals(50_000.0, ledger.countedQuotes()["bitcoin"]!!, 0.0)
    }

    /** The rates of past days are needed from the first day of anything counted: here the stored 1 January. */
    @Test fun theFirstDayIsThatOfEverythingCounted() {
        assertEquals(LocalDate.of(2025, 1, 1), ledger.firstDay())

        val earlier = Portfolio.Purchase("est_0", "ethereum", 1.0, 2_000.0, "2024-11-05", 2_000.0)
        ledger.setHeld(added(purchases = listOf(ether, earlier)))
        assertEquals(LocalDate.of(2024, 11, 5), ledger.firstDay())

        ledger.purchases.clear()
        ledger.forgetFigures()
        ledger.setHeld(added(purchases = listOf(ether)))
        assertEquals("The exchange's alone", LocalDate.of(2025, 1, 2), ledger.firstDay())
        ledger.setHeld(HeldRecords.NONE)
        assertNull(ledger.firstDay())
    }

    @Test fun withoutAPriceFromEitherTheCoinHasNoValue() {
        ledger.setHeld(added())
        quotes.remove("ethereum")
        ledger.forgetAnalytics()

        assertFalse(ledger.shownSnapshot().complete)
        assertEquals(listOf("ethereum"), ledger.shownSnapshot().missingQuotes)
        assertNull(ledger.holdingValue(ledger.shownHolding("ethereum")!!))
    }

    /** A record of a day after today: the phone's date went back since it was worked out. */
    @Test fun whatCannotBeCountedIsLeftOutAndTheStoredRecordsCountAlone() {
        val tomorrow = LocalDate.now().plusDays(2).toString()
        val early = Portfolio.Purchase("est_2", "ethereum", 1.0, 3_000.0, tomorrow, 3_000.0)
        ledger.setHeld(added())
        assertEquals("What was added before could be counted", 3, ledger.countedPurchases().size)
        assertTrue(ledger.setHeld(added(purchases = listOf(ether, early))))

        assertSame(ledger.purchases, ledger.countedPurchases())
        assertSame(ledger.balanceOperations, ledger.countedOperations())
        assertSame(ledger.analyticsSnapshot(), ledger.shownSnapshot())
        assertTrue(ledger.held().same(HeldRecords.NONE))

        assertTrue("What can be counted is, once it comes", ledger.setHeld(added()))
        assertEquals(27_500.0, ledger.shownSnapshot().invested, 1e-9)
    }

    @Test fun theListsOfTheUsersOwnRecordsKeepTheirPlaces() {
        ledger.setHeld(added())
        assertSame("In dollars they are the stored lists", ledger.purchases, ledger.shownStoredLedger().purchases)
        assertEquals(3, ledger.shownLedger().purchases.size)

        display = DisplayLedger.Display("EUR", 0.9, today) { day -> 0.95.takeIf { day == LocalDate.of(2025, 1, 1) } }
        ledger.forgetShown()

        val own = ledger.shownStoredLedger()
        assertEquals(listOf("p1"), own.purchases.map { it.id })
        assertTrue(own.operations.isEmpty())
        assertEquals("19 000 euros of that day, at today's 0.9", 19_000 / 0.9, own.purchases.single().invested, 1e-6)
        assertSame(own, ledger.shownStoredLedger())
    }

    @Test fun inAnotherCurrencyWhatIsAddedCountsAtTheRateOfItsDayToo() {
        ledger.setHeld(added())
        // 0.95 euros for a dollar on the days of the stored purchase and of the added ether; 0.9 today.
        display = DisplayLedger.Display("EUR", 0.9, today) { day -> 0.95.takeIf { day < LocalDate.of(2025, 1, 3) } }
        ledger.forgetShown()

        val shown = ledger.shownSnapshot()
        assertEquals((20_000 + 3_000) * 0.95 / 0.9 + 4_500, shown.invested, 1e-6)
        assertEquals("The added bitcoin and the sale", 2, ledger.shownAtTodaysRate())
        assertEquals("What they are worth does not depend on the day", asOne().totalValue!!, shown.totalValue!!, 1e-9)
        assertEquals("Stored in dollars", 20_000.0, ledger.analyticsSnapshot().invested, 1e-9)
    }

    @Test fun aPortfolioWithNoRecordOfItsOwnCountsWhatIsAdded() {
        ledger.purchases.clear()
        ledger.forgetFigures()
        assertFalse(ledger.hasCounted())

        ledger.setHeld(added())

        assertTrue(ledger.hasCounted())
        assertEquals(7_500.0, ledger.shownSnapshot().invested, 1e-9)
        assertTrue(ledger.analyticsSnapshot().rows.isEmpty())
    }
}
