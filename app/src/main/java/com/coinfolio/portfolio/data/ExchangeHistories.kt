package com.coinfolio.portfolio.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import java.io.File

/**
 * The histories of the connected exchanges ([ExchangeHistory]), each in its file on this phone: added to as an
 * exchange's balances and trades are read, and forgotten when its key is.
 */
object ExchangeHistories {
    /** Held while a history is read, changed and written back: balances and trades are read at the same time. */
    private val lock = Any()

    /** The time now, in milliseconds; the tests set it. */
    @VisibleForTesting internal var clock: () -> Long = System::currentTimeMillis

    private fun store(c: Context, exchange: String) =
        ExchangeHistoryStore(File(c.applicationContext.filesDir, "exchange-history"), exchange)

    /** What is kept of [exchange]'s past. */
    @JvmStatic fun of(c: Context, exchange: String): ExchangeHistory = synchronized(lock) { store(c, exchange).read() }

    /** Keeps when [snapshot] was read and, where it is not what its exchange held when last seen, what it shows. */
    internal fun saw(c: Context, snapshot: Exchanges.Snapshot) {
        change(c, snapshot.exchange) { it.saw(snapshot.at, snapshot.balances) }
    }

    /**
     * One reading of [exchange]'s trades, where there is a reason for one ([ExchangeHistory.wantsReading]) and the
     * app can read this exchange's trades: asks the exchange with a few requests and keeps what it told. True when
     * there is more to read right away. Blocks; throws what the exchange's refusal throws, keeping what was kept.
     */
    @JvmStatic fun readTrades(c: Context, exchange: String): Boolean =
        readTrades(c, exchange) { ExchangeKeys.load(c, exchange)?.let { tradeSourceOf(exchange, it) } }

    /** [readTrades] from the source that [source] gives when a reading is wanted; null when there is none. */
    internal fun readTrades(c: Context, exchange: String, source: () -> TradeSource?): Boolean {
        val history = of(c, exchange)
        val from = (if (history.wantsReading(clock())) source() else null) ?: return false
        val page = from.trades(history.reading.cursor, history.assets())
        val kept = change(c, exchange) { now ->
            // Another reading may have moved on meanwhile: its place is not gone back from.
            if (now.reading.cursor == history.reading.cursor) now.read(page, clock()) else now
        }
        return kept && page.more
    }

    /** One reading of [exchange]'s deposits and withdrawals, as [readTrades] is one of its trades. */
    @JvmStatic fun readTransfers(c: Context, exchange: String): Boolean =
        readTransfers(c, exchange) { ExchangeKeys.load(c, exchange)?.let { transferSourceOf(exchange, it) } }

    /** [readTransfers] from the source that [source] gives when a reading is wanted; null when there is none. */
    internal fun readTransfers(c: Context, exchange: String, source: () -> TransferSource?): Boolean {
        val history = of(c, exchange)
        val from = (if (history.wantsTransfers(clock())) source() else null) ?: return false
        val page = from.transfers(history.moving.cursor, clock())
        // Until they are read through they count for nothing yet ([ExchangeBooks]), so nothing new is said to be there.
        val kept = change(c, exchange, told = !page.more) { now ->
            if (now.moving.cursor == history.moving.cursor) now.moved(page, clock()) else now
        }
        return kept && page.more
    }

    /** Keeps nothing of [exchange] from now on. */
    internal fun forget(c: Context, exchange: String) {
        synchronized(lock) { store(c, exchange).delete() }
        ExchangeChanges.changed()
    }

    /**
     * Writes back the history of [exchange] as [next] makes it, and says so where it is to be [told], unless it is the
     * same or the exchange's key is gone.
     */
    private fun change(
        c: Context,
        exchange: String,
        told: Boolean = true,
        next: (ExchangeHistory) -> ExchangeHistory,
    ): Boolean =
        synchronized(lock) {
            val store = store(c, exchange)
            val history = store.read()
            val changed = next(history)
            val kept = changed !== history && Exchanges.connected(c, exchange)
            if (kept) store.write(changed)
            kept
        }.also { if (it && told) ExchangeChanges.changed() }
}
