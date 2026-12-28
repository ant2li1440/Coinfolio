package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.QuoteFetch
import com.coinfolio.portfolio.data.wallets.worthByBook
import com.coinfolio.portfolio.domain.BooksTotal
import java.util.function.BooleanSupplier
import java.util.function.Consumer

/**
 * «Итого по всем портфелям»: the main portfolio and every one not in the archive, each counted as its home page
 * counts it (with what the exchanges counted in it hold), then their sum. It only reads: nothing in the portfolios
 * changes.
 */
internal class BooksTotalDialog(private val context: Context, private val host: Host) {
    /** What the dialog needs from the activity. */
    interface Host {
        /** Reads the main portfolio and those not in the archive (CloudRepository.readAllBooks). */
        fun read(done: CloudRepository.BooksRead)

        /** True while the account that opened the dialog is still the signed-in one. */
        fun session(): BooleanSupplier

        fun question(): KitDialog.Builder

        /** Prices in USD of [ids]: fresh ones over those the app already knows; [done] runs on the main thread. */
        fun prices(ids: Set<String>, done: Consumer<Map<String, Double>>)

        /**
         * What the exchanges counted in each portfolio were worth when last read, in USD, by the portfolio's id (null
         * for the main one); each exchange is in one portfolio. By default no exchange holds anything.
         */
        fun exchanges(): Map<String?, Double> = emptyMap()

        /** What the connected wallets counted in each portfolio are worth, as [exchanges]; by default there is none. */
        fun wallets(): Map<String?, Double> = emptyMap()
    }

    /** Shows «Считаем…», then the total, or why it could not be read; a closed dialog or another account stops it. */
    fun show() {
        val session = host.session()
        val dialog = host.question().setTitle(text(R.string.books_total))
            .setMessage(text(R.string.books_total_counting))
            .setNegativeButton(text(R.string.close), null)
            .show()
        val live = { session.asBoolean && dialog.isShowing }
        host.read { books, error ->
            if (!live()) return@read
            if (books == null) {
                dialog.setMessage(error)
            } else {
                host.prices(BooksTotal.coins(books)) { prices ->
                    if (live()) dialog.setMessage(describe(books, prices))
                }
            }
        }
    }

    /** [books] at [prices], with what their exchanges and wallets hold ([describe]). */
    private fun describe(books: List<BooksTotal.Book>, prices: Map<String, Double>): String {
        val exchanges = host.exchanges()
        val wallets = host.wallets()
        val held = (exchanges.keys + wallets.keys).associateWith { (exchanges[it] ?: 0.0) + (wallets[it] ?: 0.0) }
        val where = when {
            wallets.values.none { it > 0 } -> R.string.where_exchanges
            exchanges.values.none { it > 0 } -> R.string.where_wallets
            else -> R.string.where_both
        }
        return describe(BooksTotal.of(books, prices, held), text(where))
    }

    /**
     * A line for each portfolio (its value with its exchanges · its result), then the value, the money put in and the
     * result of all; and, when an exchange is counted, how much of the value the exchanges are and that they are in
     * the value alone.
     */
    fun describe(total: BooksTotal, where: String = text(R.string.where_exchanges)): String {
        val lines = total.lines.mapTo(mutableListOf()) {
            Texts.get(
                context, R.string.books_total_line, it.book.name,
                money(it.value), signed(it.snapshot.totalProfit),
            )
        }
        lines += ""
        lines += Texts.get(context, R.string.books_total_value, money(total.value))
        lines += Texts.get(context, R.string.books_total_invested, Formats.money(total.invested))
        val percent = total.percent?.let { " (${Formats.signedPercent(it)})" }.orEmpty()
        lines += Texts.get(context, R.string.books_total_result, signed(total.result) + percent)
        if (total.exchanges > 0) {
            lines += ""
            lines += Texts.get(context, R.string.books_total_exchanges, Formats.money(total.exchanges), where)
        }
        if (total.missing.isNotEmpty()) {
            lines += ""
            lines += Texts.get(context, R.string.books_total_missing, total.missing.joinToString(", "))
        }
        return lines.joinToString("\n")
    }

    private fun text(id: Int) = Texts.get(context, id)

    private fun money(value: Double?) = value?.let(Formats::money) ?: NONE

    private fun signed(value: Double?) = value?.let(Formats::signedMoney) ?: NONE

    companion object {
        private const val NONE = "—"

        /** The prices the app already knows ([known]), with the fresh ones of [fetch] over them. */
        @JvmStatic
        fun prices(known: Map<String, Double>, fetch: QuoteFetch): Map<String, Double> =
            known + fetch.snapshot?.prices.orEmpty()

        /**
         * [Host.exchanges] in the app: what each portfolio's exchanges were worth when last read. An exchange
         * connected before exchanges were counted in portfolios is given the portfolio [open] first (null is the
         * main one), as on the home page.
         */
        @JvmStatic
        fun exchanges(c: Context, open: String?): Map<String?, Double> {
            Exchanges.adopt(c, open)
            return Exchanges.worthByBook(c)
        }

        /** The dialog of the activity [a]: its account, its dialogs, the prices its pages show and fresh ones. */
        @JvmStatic
        fun of(a: MainActivity) = BooksTotalDialog(
            a,
            object : Host {
                override fun read(done: CloudRepository.BooksRead) {
                    val repository = a.account.repository
                    if (repository == null) {
                        done.read(null, Texts.get(a, R.string.books_total_signed_out))
                    } else {
                        repository.readAllBooks(a.account.books, done)
                    }
                }

                override fun session(): BooleanSupplier = a.account.session()

                override fun question(): KitDialog.Builder = a.dialogs().question()

                override fun prices(ids: Set<String>, done: Consumer<Map<String, Double>>) {
                    AppContainer.of(a).quotes.fetchIn(a, ids) { done.accept(prices(a.models.quotes(), it)) }
                }

                override fun exchanges(): Map<String?, Double> = exchanges(a, a.account.activeBook)

                override fun wallets(): Map<String?, Double> =
                    AppContainer.of(a).walletRepository.state.value.worthByBook()
            },
        )
    }
}
