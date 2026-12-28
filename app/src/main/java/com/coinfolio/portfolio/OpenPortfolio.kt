package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.PortfolioAnalytics

/** The open portfolio and the account's others, as the page of a wallet needs them to count the wallet in one. */
internal interface OpenPortfolio {
    /** The open portfolio's id; null for the main one. */
    val id: String?

    /** What the pages call the open portfolio. */
    val title: String

    /** The name of the portfolio [book] (null is the main one); null when it is none the account is known to have. */
    fun name(book: String?): String?

    /** The portfolios a wallet can be moved to from the open one: the main one first and none from the archive. */
    fun others(): List<String?>

    /** The coins the open portfolio's records hold some of, by CoinGecko's ids. */
    fun recorded(): Set<String>

    /** The records are loaded; when they are not, the user is told to wait. */
    fun ready(): Boolean
}

/** [OpenPortfolio] of the account signed in. */
internal class AccountPortfolio(private val a: MainActivity) : OpenPortfolio {
    override val id: String? get() = a.account.activeBook

    override val title: String get() = BooksScreen.name(a, a.account.books, id)

    override fun name(book: String?): String? = ExchangesScreen.knownBook(a, a.account.books, book)

    override fun others(): List<String?> =
        (listOf(null) + a.account.books.filter { !it.archived }.map { it.id }).filter { it != id }

    /** A coin with a broken balance is recorded too; none is said while the figures cannot be calculated. */
    override fun recorded(): Set<String> = try {
        a.records.analyticsSnapshot().rows.filter { held(it) }.map { it.coin }.toSet()
    } catch (ignored: IllegalArgumentException) {
        emptySet()
    }

    override fun ready(): Boolean = a.requireLedgerReady()

    private fun held(row: PortfolioAnalytics.Row) = !row.holding.balanceValid || row.holding.quantity > 0
}
