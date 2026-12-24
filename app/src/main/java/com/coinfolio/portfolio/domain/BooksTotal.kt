package com.coinfolio.portfolio.domain

import java.util.TreeSet

/**
 * The total of several portfolios: each one counted as the home page counts it (its value at today's quotes, what is
 * still invested, the result with what sales realised), then added up. A sum is known only while it is known in every
 * portfolio. Other assets are not counted, as on the home page. All amounts are in USD.
 *
 * What the exchanges counted in a portfolio hold adds to its value alone, as on its home page: it has no purchase
 * price, so what is invested and the result stay those of the records.
 */
class BooksTotal private constructor(val lines: List<Line>) {
    /** A portfolio's records; [id] is null for the main portfolio. */
    class Book(
        val id: String?,
        val name: String,
        val purchases: List<Portfolio.Purchase>,
        val operations: List<Portfolio.BalanceOperation>,
    ) {
        val holdings: List<Portfolio.Holding> by lazy { Portfolio.holdings(purchases, operations) }
    }

    /**
     * One portfolio, as its home page shows it: the figures of its records ([snapshot]) and what the exchanges
     * counted in it are worth ([exchanges], USD; 0 when none is).
     */
    class Line(val book: Book, val snapshot: PortfolioAnalytics.Snapshot, val exchanges: Double = 0.0) {
        /** What the portfolio is worth with its exchanges; null while its records have no value. */
        val value: Double? get() = snapshot.totalValue?.let { it + exchanges }
    }

    /** What all the portfolios are worth; null while one of them has no value (a coin without a quote). */
    val value: Double? = sum { it.value }

    /** What the exchanges add to [value], in all the portfolios. */
    val exchanges: Double = lines.sumOf { it.exchanges }

    /** What is still invested in all of them; NaN when one portfolio's cannot be counted, as on the home page. */
    val invested: Double = lines.sumOf { it.snapshot.invested }

    /** The result of all of them, with what sales realised; null while one of them has none. */
    val result: Double? = sum { it.snapshot.totalProfit }

    /** [result] in percent of [invested], as on the home page: only while both are known and [invested] is above 0. */
    val percent: Double?
        get() = result?.takeIf { invested > 0 }?.let { it / invested * PERCENT }

    /** The coins without a quote, in any of the portfolios. */
    val missing: Set<String> get() = lines.flatMapTo(TreeSet()) { it.snapshot.missingQuotes }

    private fun sum(part: (Line) -> Double?): Double? {
        var total = 0.0
        for (line in lines) total += part(line) ?: return null
        return total
    }

    companion object {
        private const val PERCENT = 100.0

        /** The coins to ask quotes for: every coin in [books]. */
        @JvmStatic fun coins(books: List<Book>): Set<String> =
            books.flatMapTo(TreeSet()) { book -> book.holdings.map { it.coin } }

        /** [books] counted at [quotes] (USD for one coin, by CoinGecko id). */
        @JvmStatic fun of(books: List<Book>, quotes: Map<String, Double>): BooksTotal = of(books, quotes, emptyMap())

        /**
         * [books] counted at [quotes], each with what its exchanges are worth: [exchanges] by the portfolio's id
         * (null for the main one). What is given for a portfolio that is none of [books] is not counted.
         */
        @JvmStatic
        fun of(books: List<Book>, quotes: Map<String, Double>, exchanges: Map<String?, Double>): BooksTotal =
            BooksTotal(
                books.map { book ->
                    val held = exchanges[book.id]?.takeIf { it.isFinite() && it > 0 } ?: 0.0
                    Line(book, PortfolioAnalytics.calculate(book.holdings, quotes, emptyMap()), held)
                },
            )
    }
}
