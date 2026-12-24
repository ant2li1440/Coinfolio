package com.coinfolio.portfolio.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The total of all portfolios, to the cent: each portfolio counted as its home page counts it (value at today's
 * quotes, what is still invested at average cost, the result with what sales realised), then added up.
 */
class BooksTotalTest {
    /** One bitcoin bought at 30 000, half of it sold for 25 000: 10 000 realised, 15 000 still invested. */
    private val main = BooksTotal.Book(
        null, "Основной",
        listOf(Portfolio.Purchase("a", "bitcoin", 1.0, 30_000.0, "2024-01-10", 30_000.0)),
        listOf(Portfolio.BalanceOperation.sale("s", "bitcoin", 0.5, 50_000.0, 25_000.0, "2024-06-01", "")),
    )

    /** Two ether bought at 1 500. */
    private val trading = BooksTotal.Book(
        "b1", "Трейдинг",
        listOf(Portfolio.Purchase("b", "ethereum", 2.0, 1_500.0, "2024-02-01", 3_000.0)),
        emptyList(),
    )

    private val quotes = mapOf("bitcoin" to 60_000.0, "ethereum" to 2_500.0)

    @Test fun eachPortfolioIsCountedAsItsHomePageCountsIt() {
        val total = BooksTotal.of(listOf(main, trading), quotes)

        assertEquals(listOf(main, trading), total.lines.map { it.book })
        for (line in total.lines) {
            val home = PortfolioAnalytics.calculate(Portfolio.holdings(line.book.purchases, line.book.operations),
                quotes, emptyMap())
            assertEquals(
                listOf(home.totalValue, home.invested, home.totalProfit),
                listOf(line.snapshot.totalValue, line.snapshot.invested, line.snapshot.totalProfit),
            )
        }
        assertEquals(listOf(30_000.0, 5_000.0), total.lines.map { it.snapshot.totalValue })
        assertEquals(listOf(15_000.0, 3_000.0), total.lines.map { it.snapshot.invested })
        assertEquals(listOf(25_000.0, 2_000.0), total.lines.map { it.snapshot.totalProfit })
    }

    @Test fun theTotalAddsThemUp() {
        val total = BooksTotal.of(listOf(main, trading), quotes)

        assertEquals(35_000.0, total.value)
        assertEquals(18_000.0, total.invested, 0.0)
        assertEquals(27_000.0, total.result)
        assertEquals(150.0, total.percent)
        assertEquals(emptySet<String>(), total.missing)
    }

    /** Ether has no quote: what all portfolios are worth is not known, what is invested still is. */
    @Test fun aCoinWithoutAQuoteLeavesTheValueAndResultUnknown() {
        val total = BooksTotal.of(listOf(main, trading), mapOf("bitcoin" to 60_000.0))

        assertNull(total.value)
        assertEquals(18_000.0, total.invested, 0.0)
        assertNull(total.result)
        assertNull(total.percent)
        assertEquals(setOf("ethereum"), total.missing)
    }

    /** Nothing invested (a new account, or everything sold): no percent of nothing. */
    @Test fun nothingInvestedHasNoPercent() {
        val empty = BooksTotal.Book(null, "Основной", emptyList(), emptyList())

        val total = BooksTotal.of(listOf(empty), quotes)

        assertEquals(0.0, total.invested, 0.0)
        assertNull(total.percent)
    }

    @Test fun quotesAreAskedForEveryCoinOfEveryPortfolio() {
        assertEquals(setOf("bitcoin", "ethereum"), BooksTotal.coins(listOf(main, trading)))
    }

    /** An exchange counted in the main portfolio holds 1 200, one counted in «Трейдинг» 300. */
    private val held = mapOf(null to 1_200.0, "b1" to 300.0)

    /** What a portfolio's exchanges hold has no purchase price: it is in the value, and in nothing else. */
    @Test fun whatAPortfoliosExchangesHoldAddsToItsValueAlone() {
        val records = BooksTotal.of(listOf(main, trading), quotes)
        val total = BooksTotal.of(listOf(main, trading), quotes, held)

        assertEquals(listOf(31_200.0, 5_300.0), total.lines.map { it.value })
        assertEquals(listOf(1_200.0, 300.0), total.lines.map { it.exchanges })
        assertEquals(36_500.0, total.value)
        assertEquals(1_500.0, total.exchanges, 0.0)
        assertEquals(18_000.0, total.invested, 0.0)
        assertEquals(27_000.0, total.result)
        assertEquals(150.0, total.percent)
        assertEquals(records.lines.map { it.snapshot.totalValue }, total.lines.map { it.snapshot.totalValue })
        assertEquals(records.lines.map { it.snapshot.totalProfit }, total.lines.map { it.snapshot.totalProfit })
    }

    /** With no exchange the total is the one of the records, to the cent. */
    @Test fun withoutExchangesTheTotalIsTheRecordsOwn() {
        val records = BooksTotal.of(listOf(main, trading), quotes)
        val total = BooksTotal.of(listOf(main, trading), quotes, emptyMap())

        assertEquals(35_000.0, total.value)
        assertEquals(records.value, total.value)
        assertEquals(0.0, total.exchanges, 0.0)
        assertEquals(0.0, records.exchanges, 0.0)
        assertEquals(listOf(30_000.0, 5_000.0), total.lines.map { it.value })
        assertEquals(records.lines.map { it.value }, total.lines.map { it.value })
    }

    /**
     * An exchange counted in a portfolio that is not added up (one in the archive) is not counted, and neither is a
     * sum that is no amount.
     */
    @Test fun anExchangeOfAPortfolioNotAddedUpIsLeftOut() {
        val odd = mapOf("archived" to 900.0, "b1" to Double.NaN, null to -5.0)

        val total = BooksTotal.of(listOf(main, trading), quotes, odd)

        assertEquals(35_000.0, total.value)
        assertEquals(0.0, total.exchanges, 0.0)
    }

    /** A coin without a quote leaves the value unknown, exchanges or not. */
    @Test fun aCoinWithoutAQuoteLeavesTheValueUnknownWithExchangesToo() {
        val total = BooksTotal.of(listOf(main, trading), mapOf("bitcoin" to 60_000.0), held)

        assertNull(total.value)
        assertEquals(listOf(31_200.0, null), total.lines.map { it.value })
        assertEquals(1_500.0, total.exchanges, 0.0)
        assertEquals(18_000.0, total.invested, 0.0)
        assertNull(total.result)
    }

    /** A portfolio with no record and an exchange is worth what the exchange holds: nothing invested, no result. */
    @Test fun aPortfolioOfAnExchangeAloneIsWorthWhatItHolds() {
        val empty = BooksTotal.Book(null, "Основной", emptyList(), emptyList())

        val total = BooksTotal.of(listOf(empty, trading), quotes, mapOf(null to 30_029.4))

        assertEquals(listOf(30_029.4, 5_000.0), total.lines.map { it.value })
        assertEquals(35_029.4, total.value!!, 1e-9)
        assertEquals(3_000.0, total.invested, 0.0)
        assertEquals(2_000.0, total.result)
        assertEquals(listOf(0.0, 2_000.0), total.lines.map { it.snapshot.totalProfit })
    }
}
