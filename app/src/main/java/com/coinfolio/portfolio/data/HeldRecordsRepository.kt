package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.domain.Portfolio
import java.util.function.Consumer
import java.util.function.Supplier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the exchanges add to the open portfolio's records ([HeldRecords]), worked out off the main thread each time
 * it may have changed ([ExchangeChanges], or [again] for a change of the portfolio itself), with the prices of past
 * days it lacked looked up after ([ExchangeDayPrices]): a price found is such a change, and it is worked out again.
 */
class HeldRecordsRepository(
    context: Context,
    private val finder: ExchangeDayPrices.Finder = ExchangeDayPrices.live,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val wallets: Wallets = Wallets { emptyList() },
    private val books: Books = Books { c, open ->
        ExchangeBooks.held(c, open.book, open.own, wallets = wallets.countedIn(open.book))
    },
) {
    /** Works out what the exchanges add to a portfolio: [ExchangeBooks.held], but in tests of what follows it. */
    fun interface Books {
        fun held(c: Context, open: Open): HeldReading
    }

    /** Tells the followed addresses of the wallets counted in a portfolio (its id; null is the main one). */
    fun interface Wallets {
        fun countedIn(book: String?): List<OwnAddress>
    }

    /** The portfolio that is open ([book]; null is the main one) and the coins its user keeps ([own]). */
    class Open(val book: String?, val own: List<Portfolio.Asset>)

    private val app = context.applicationContext
    private val asked = MutableStateFlow(0L)

    /** The open portfolio or the coins kept in it changed: what the exchanges add is worked out again. */
    fun again() = asked.update { it + 1 }

    /**
     * What the exchanges add to the portfolio that [open] tells of at the time (null while none is open: nothing
     * is added then), now and after each change. A working-out that a change overtakes is dropped, and so is its
     * looking-up of prices. [open] is asked on the collector's thread.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun held(open: () -> Open?): Flow<HeldRecords> =
        ExchangeChanges.count.combine(asked) { _, _ -> }.transformLatest {
            val portfolio = open()
            // With no exchange counted in it, which is most portfolios, there is nothing to leave this thread for.
            if (portfolio == null || ExchangeBooks.counted(app, portfolio.book).isEmpty()) {
                emit(HeldRecords.NONE)
            } else {
                val reading = withContext(io) { worked(portfolio) }
                emit(reading.records)
                val lacked = reading.unpriced
                if (lacked.isNotEmpty()) withContext(io) { ExchangeDayPrices.find(app, lacked, finder) }
            }
        }

    /**
     * What the exchanges add to [portfolio]: nothing when it cannot be worked out. Whatever is wrong with what is
     * kept of an exchange is no reason for the app to stop each time it starts: the exchanges count by their
     * balances then, as before.
     */
    private fun worked(portfolio: Open): HeldReading = try {
        books.held(app, portfolio)
    } catch (ignored: RuntimeException) {
        HeldReading(HeldRecords.NONE, emptySet())
    }

    /** [held] in [scope]: [got] is told each working-out until [scope] is cancelled. */
    fun heldIn(scope: CoroutineScope, open: Supplier<Open?>, got: Consumer<HeldRecords>): Job =
        scope.launch { held(open::get).collect(got::accept) }
}
