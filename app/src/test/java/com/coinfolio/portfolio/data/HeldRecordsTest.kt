package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When two workings-out of what the exchanges add are the same: every figure a page may show of them is, and what
 * the list of assets asks of them (what is an estimate, which balances are accounted for, the prices told).
 */
class HeldRecordsTest {
    private fun purchase(quantity: Double = 0.5, price: Double = 60_000.0, invested: Double = 30_000.0) =
        Portfolio.Purchase("b1", "bitcoin", quantity, price, "2024-03-05", invested)

    private fun sale(quantity: Double = 0.1, proceeds: Double = 6_500.0, note: String = "Binance") =
        Portfolio.BalanceOperation.sale("s1", "bitcoin", quantity, 65_000.0, proceeds, "2024-03-09", note)

    private fun records(
        purchases: List<Portfolio.Purchase> = listOf(purchase()),
        operations: List<Portfolio.BalanceOperation> = listOf(sale()),
        estimated: Set<String> = setOf("b1"),
        covered: Map<String, Set<String>> = mapOf("binance" to setOf("BTC")),
        quotes: Map<String, Double> = mapOf("bitcoin" to 64_000.0),
    ) = HeldRecords(purchases, operations, estimated, covered, quotes)

    @Test fun recordsMadeAnewOfTheSameAreTheSame() {
        assertTrue(records().same(records()))
        assertTrue(HeldRecords.NONE.same(HeldRecords()))
    }

    @Test fun anotherPurchaseIsAnother() {
        assertFalse("None", records().same(records(purchases = emptyList())))
        assertFalse("Its quantity", records().same(records(purchases = listOf(purchase(quantity = 0.6)))))
        assertFalse("Its price", records().same(records(purchases = listOf(purchase(price = 61_000.0)))))
        assertFalse("What was paid", records().same(records(purchases = listOf(purchase(invested = 30_001.0)))))
    }

    @Test fun anotherSaleIsAnother() {
        assertFalse("None", records().same(records(operations = emptyList())))
        assertFalse("Its quantity", records().same(records(operations = listOf(sale(quantity = 0.2)))))
        assertFalse("What it brought", records().same(records(operations = listOf(sale(proceeds = 6_400.0)))))
        assertFalse("Its note", records().same(records(operations = listOf(sale(note = "Ушло с Binance")))))
    }

    @Test fun whatIsAnEstimateWhatIsAccountedForAndThePricesToldTellThemApart() {
        assertFalse(records().same(records(estimated = emptySet())))
        assertFalse(records().same(records(covered = mapOf("binance" to setOf("BTC", "ETH")))))
        assertFalse(records().same(records(covered = mapOf("okx" to setOf("BTC")))))
        assertFalse(records().same(records(quotes = mapOf("bitcoin" to 64_001.0))))
    }

    @Test fun aBalanceIsAccountedForOnTheExchangeItIsOn() {
        val records = records()

        assertTrue(records.covers("binance", "BTC"))
        assertFalse(records.covers("binance", "ETH"))
        assertFalse(records.covers("okx", "BTC"))
    }
}
