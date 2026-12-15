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
}
