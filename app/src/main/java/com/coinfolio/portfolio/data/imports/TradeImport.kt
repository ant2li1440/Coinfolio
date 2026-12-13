package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.util.Locale

/** The ledger a file's trades go into: the ids of its purchases and operations, and of the coins the user added. */
class Ledger(val purchases: Set<String>, val operations: Set<String>, val coins: Set<String>)

/** A row of a trades file that adds nothing to the ledger, and why: its [line] in the file's table. */
sealed class LeftOut {
    abstract val line: Int

    /** The ledger has every record of the trade already: the file was read before. */
    data class Known(override val line: Int) : LeftOut()

    /** The row is not a trade, for [problem]. */
    data class NotATrade(override val line: Int, val problem: RowProblem) : LeftOut()

    /** The trade needs the USD price of [leg] on [date], and it is not known. */
    data class Unpriced(override val line: Int, val leg: Leg, val date: String) : LeftOut()

    /** The trade's figures cannot be a trade, or the app refuses its records for [reason] (null: no reason told). */
    data class Invalid(override val line: Int, val reason: String?) : LeftOut()

    /** No coin changed hands: a currency for dollars, one stablecoin for another. */
    data class NoCoin(override val line: Int) : LeftOut()
}

/**
 * What a trades file adds to the ledger: the [purchases] and [operations] it does not have yet (a swap is one of
 * each), the [assets] of their coins the user keeps neither by hand nor in the catalog, and the rows that add nothing
 * ([leftOut]), in the order of the file.
 */
class ImportPlan(
    val purchases: List<Purchase>,
    val operations: List<BalanceOperation>,
    val assets: List<Portfolio.Asset>,
    val leftOut: List<LeftOut>,
)

/** A trades file's rows made into the records the ledger does not have yet. */
object TradeImport {
    /**
     * The source of the ids of records read from trades files: one for all of them, so a trade read again, however
     * its file is read, gets the same ids.
     */
    const val SOURCE = "trades-file"

    /** How a coin added by an import is drawn until the user changes it: as the app draws a coin it does not know. */
    private const val GLYPH = "\u25C8"

    /**
     * The USD prices, by day, that the trades among [rows] need to become records: of a currency paid or received,
     * of both coins of a swap, and of a fee in neither side of its trade.
     */
    fun pricesNeeded(rows: List<FileRow>): Set<Pair<Leg, String>> =
        rows.filterIsInstance<FileRow.Read>().flatMap { needed(it.trade) }.toSet()

    private fun needed(trade: Trade): List<Pair<Leg, String>> {
        val sides = listOf(trade.paid.leg, trade.received.leg)
        val legs = mutableListOf<Leg>()
        if (sides.any { it is Leg.Coin }) {
            legs += sides.filterIsInstance<Leg.Money>()
            if (sides.all { it is Leg.Coin }) legs += sides
            trade.fee?.leg?.takeIf { it != Leg.Usd && it !in sides }?.let { legs += it }
        }
        return legs.map { it to trade.date }
    }

    /**
     * What [rows] add to [ledger], their trades made into records by [records]; a coin added gets its name from
     * [names] (by id), or its symbol.
     */
    fun plan(
        rows: List<FileRow>,
        records: TradeRecords,
        ledger: Ledger,
        names: Map<String, String> = emptyMap(),
    ): ImportPlan {
        val reads = rows.filterIsInstance<FileRow.Read>()
        val outcomes = reads.map { it.line }.zip(records.of(reads.map { it.trade })).toMap()
        val symbols = reads.flatMap { listOf(it.trade.paid.leg, it.trade.received.leg) }
            .filterIsInstance<Leg.Coin>().associate { it.id to it.symbol }
        val plan = Plan(ledger, symbols, names)
        for (row in rows) {
            when (row) {
                is FileRow.Skipped -> plan.leftOut += LeftOut.NotATrade(row.line, row.problem)
                is FileRow.Read -> outcomes[row.line]?.let { plan.add(row.line, it) }
            }
        }
        return ImportPlan(plan.purchases, plan.operations, plan.assets.values.toList(), plan.leftOut)
    }

    private class Plan(
        private val ledger: Ledger,
        private val symbols: Map<String, String>,
        private val names: Map<String, String>,
    ) {
        val purchases = mutableListOf<Purchase>()
        val operations = mutableListOf<BalanceOperation>()
        val assets = LinkedHashMap<String, Portfolio.Asset>()
        val leftOut = mutableListOf<LeftOut>()

        fun add(line: Int, outcome: Outcome) {
            when (outcome) {
                is Outcome.Records -> records(line, outcome)
                is Outcome.NoPrice -> leftOut += LeftOut.Unpriced(line, outcome.leg, outcome.date)
                Outcome.Invalid -> leftOut += LeftOut.Invalid(line, null)
                Outcome.NoCoin -> leftOut += LeftOut.NoCoin(line)
            }
        }

        /** The records of a trade the ledger does not have yet; a trade whose records the app refuses is invalid. */
        private fun records(line: Int, outcome: Outcome.Records) {
            val purchase = outcome.purchase?.takeIf { it.id !in ledger.purchases }
            val sale = outcome.sale?.takeIf { it.id !in ledger.operations }
            val refused = try {
                purchase?.let { Portfolio.validate(it) }
                sale?.let { Portfolio.validate(it) }
                null
            } catch (refusal: IllegalArgumentException) {
                LeftOut.Invalid(line, refusal.message)
            }
            when {
                purchase == null && sale == null -> leftOut += LeftOut.Known(line)
                refused != null -> leftOut += refused
                else -> {
                    if (purchase != null) {
                        purchases += purchase
                        coin(purchase.coin)
                    }
                    if (sale != null) {
                        operations += sale
                        coin(sale.coin)
                    }
                }
            }
        }

        private fun coin(id: String) {
            if (id in ledger.coins || id in assets || Portfolio.ASSETS.any { it.id == id }) return
            val symbol = symbols[id] ?: id.uppercase(Locale.ROOT)
            assets[id] = Portfolio.Asset(id, symbol, names[id] ?: symbol, GLYPH)
        }
    }
}
