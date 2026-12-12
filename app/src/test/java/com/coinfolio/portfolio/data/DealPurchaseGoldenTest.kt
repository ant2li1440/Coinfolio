package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.GoldenLedgerTest
import com.coinfolio.portfolio.GoldenLedgerTest.CENT
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.google.firebase.firestore.DocumentSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * Purchases in another currency must not move a cent of what the app shows for purchases in USD. The ledger of
 * [GoldenLedgerTest], whose figures were worked out by hand, is stored as Firestore documents and read back:
 * first as every version stores it (all in USD), then with its first purchase paid in euros at a rate that gives
 * the same dollars. Both must give that test's figures, and the ledger must reach the calculations unchanged.
 */
class DealPurchaseGoldenTest {
    /** A stored document with [fields], as Firestore gives it back. */
    private fun document(id: String, fields: Map<String, Any?>): DocumentSnapshot {
        val document = mock(DocumentSnapshot::class.java)
        `when`(document.id).thenReturn(id)
        `when`(document.get(anyString())).thenAnswer { fields[it.getArgument(0)] }
        `when`(document.contains(anyString())).thenAnswer { fields.containsKey(it.getArgument<String>(0)) }
        return document
    }

    /** [purchases] written as the app writes them and read back. */
    private fun storedAndRead(purchases: List<Portfolio.Purchase>): List<Portfolio.Purchase> =
        purchases.map { CloudDocuments.parse(document(it.id, CloudDocuments.fields(it) - "updatedAt")) }

    private fun assertSameLedger(expected: List<Portfolio.Purchase>, read: List<Portfolio.Purchase>) {
        assertEquals(expected.size, read.size)
        for ((want, got) in expected.zip(read)) {
            assertEquals(listOf(want.id, want.coin, want.date), listOf(got.id, got.coin, got.date))
            // Exactly the same numbers, so every calculation that reads them gives exactly the same results.
            assertEquals(want.quantity, got.quantity, 0.0)
            assertEquals(want.price, got.price, 0.0)
            assertEquals(want.invested, got.invested, 0.0)
        }
    }

    /** The figures of [GoldenLedgerTest] for [purchases] with its operations and prices. */
    private fun assertGoldenFigures(purchases: List<Portfolio.Purchase>) {
        val holdings = Portfolio.holdings(purchases, GoldenLedgerTest.operations())
        val btc = holdings.single { it.coin == "bitcoin" }
        assertEquals(46666.67, btc.tradeAverage, CENT)
        assertEquals(35150.00, btc.grossCost, CENT)
        assertEquals(21071.23, btc.cost, CENT)
        assertEquals(6871.23, btc.realized, CENT)
        assertEquals(46929.24, btc.average, CENT)
        val snapshot = PortfolioAnalytics.calculate(holdings, GoldenLedgerTest.prices(), emptyMap())
        assertTrue(snapshot.complete)
        assertEquals(50270.00, snapshot.totalValue!!, CENT)
        assertEquals(31391.23, snapshot.invested, CENT)
        assertEquals(31050.00, snapshot.totalProfit!!, CENT)
    }

    @Test fun purchasesStoredInUsdReadBackAsTheSamePurchasesWithTheSameTotals() {
        val ledger = GoldenLedgerTest.purchases()
        val read = storedAndRead(ledger)
        assertSameLedger(ledger, read)
        assertTrue("a purchase in USD has no deal", read.all { it.deal == null })
        assertGoldenFigures(read)
    }

    @Test fun purchasesInUsdAreStoredAsEveryVersionStoresThem() {
        for (purchase in GoldenLedgerTest.purchases()) {
            assertEquals(setOf("coin", "quantity", "price", "date", "invested", "updatedAt"),
                CloudDocuments.fields(purchase).keys)
        }
    }

    @Test fun aPurchasePaidInEurosAtItsRateGivesTheSameTotalsAsInUsd() {
        val ledger = GoldenLedgerTest.purchases()
        val first = ledger.first()
        assertEquals("the golden ledger's first purchase", listOf(40000.0, 20100.0),
            listOf(first.price, first.invested))
        // 0.5 BTC at 32 000 EUR, 16 080 EUR in all, 1 EUR = 1.25 USD: 40 000 and 20 100 USD.
        val inEuros = Portfolio.Purchase(first.id, first.coin, first.quantity, first.date,
            Deal("EUR", 32000.0, 16080.0, 1.25))
        val read = storedAndRead(listOf(inEuros) + ledger.drop(1))
        assertSameLedger(ledger, read)
        assertEquals("EUR", read.first().deal!!.currency)
        assertNull(read[1].deal)
        assertGoldenFigures(read)
    }
}
