package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.imports.FileDates.Order
import java.math.BigDecimal
import java.time.ZoneOffset
import java.util.Locale

/** Why a row of a trades file is not a trade. */
sealed class RowProblem {
    /** The cell of [role] is empty. */
    data class Empty(val role: Role) : RowProblem()

    /** The cell of [role], [text], is not a number. */
    data class NotANumber(val role: Role, val text: String) : RowProblem()

    /** The time of the trade, [text], is not a date. */
    data class NotADate(val text: String) : RowProblem()

    /** The side, [text], is neither a purchase nor a sale: a deposit, a transfer, a reward. */
    data class NotATrade(val text: String) : RowProblem()

    /** The market, [text], cannot be split into its two tickers. */
    data class NotAPair(val text: String) : RowProblem()

    /** The coin of [ticker] is not known: the user says which it is, or leaves its trades out. */
    data class Unmatched(val ticker: Ticker) : RowProblem()
}

/** A row of a trades file read: its [line] in the file's table (0 for the first) and what it is. */
sealed class FileRow {
    abstract val line: Int

    /** The row is [trade]. */
    data class Read(override val line: Int, val trade: Trade) : FileRow()

    /** The row is not a trade, for [problem]. */
    data class Skipped(override val line: Int, val problem: RowProblem) : FileRow()
}

/**
 * The trades in the rows of [table] under its names ([columns]), their figures read by [numbers] and [dates]:
 * - a purchase pays the quote's total for the quantity of the coin; a sale pays the quantity for the total;
 * - the total is the file's own when it has one, else the quantity at the price;
 * - a fee whose asset is not written is in the quote, and a fee of 0 or of nothing written is none;
 * - the signs of figures are not looked at: the side says which way the trade went;
 * - a market in a pair column is split into its tickers; without one, the coin and its quote have columns of their own;
 * - a ticker is the coin [chosen] gives for its symbol (in upper case), the user's choice, else what [tickers] says;
 * - a role no column holds is what the user said for every row ([Columns.fixed]): a side of [BUY] or [SELL], a quote.
 *
 * A trade's key is the exchange's number of it with its market, when the file has one, else the cells of its row:
 * both are the same each time the file is read. Empty rows and rows repeating the names are left out.
 */
class TradeRows(
    private val table: CsvTable,
    private val columns: Columns,
    private val tickers: Tickers,
    private val numbers: FileNumbers,
    private val dates: FileDates,
    private val chosen: Map<String, Leg> = emptyMap(),
) {
    init {
        require(columns.missing().isEmpty()) { "columns missing: ${columns.missing()}" }
    }

    /** Each row under the names (each row, when the file names no column), in the order of the file. */
    fun read(): List<FileRow> {
        val names = columns.names(table)
        return table.rows.withIndex().drop(columns.header + 1)
            .filter { (_, cells) -> cells.any { it.isNotBlank() } && cells != names }
            .map { (line, cells) -> Cells(cells).row(line) }
    }

    private inner class Cells(private val cells: List<String>) {
        fun row(line: Int): FileRow = try {
            FileRow.Read(line, trade())
        } catch (skip: Skip) {
            FileRow.Skipped(line, skip.problem)
        }

        private fun trade(): Trade {
            val time = text(Role.TIME)
            val date = dates.dayOf(time) ?: throw Skip(RowProblem.NotADate(time))
            val buys = buys()
            val (baseTicker, quoteTicker) = market()
            val base = legOf(baseTicker)
            val quote = legOf(quoteTicker)
            val quantity = number(Role.QUANTITY)
            val total = when {
                filled(Role.TOTAL) || columns.of(Role.PRICE) == null -> number(Role.TOTAL)
                else -> quantity.multiply(number(Role.PRICE))
            }
            val coins = Amount(base, quantity.toDouble())
            val money = Amount(quote, total.toDouble())
            val key = idOf()?.let { listOf(it, baseTicker, quoteTicker).joinToString(KEY_SEPARATOR) }
                ?: cells.joinToString(KEY_SEPARATOR) { it.trim() }
            return if (buys) Trade(key, date, money, coins, fee(quote)) else Trade(key, date, coins, money, fee(quote))
        }

        private fun buys(): Boolean {
            val side = text(Role.SIDE)
            return when (side.lowercase(Locale.ROOT)) {
                in BUYS -> true
                in SELLS -> false
                else -> throw Skip(RowProblem.NotATrade(side))
            }
        }

        /** The tickers of the coin and its quote, in upper case. */
        private fun market(): Pair<String, String> = if (columns.of(Role.PAIR) != null) {
            val pair = text(Role.PAIR)
            Tickers.split(pair) ?: throw Skip(RowProblem.NotAPair(pair))
        } else {
            text(Role.BASE).uppercase(Locale.ROOT) to text(Role.QUOTE).uppercase(Locale.ROOT)
        }

        private fun legOf(symbol: String): Leg = chosen[symbol] ?: when (val ticker = tickers.of(symbol)) {
            is Ticker.Known -> ticker.leg
            else -> throw Skip(RowProblem.Unmatched(ticker))
        }

        private fun fee(quote: Leg): Amount? {
            val quantity = if (filled(Role.FEE)) number(Role.FEE) else BigDecimal.ZERO
            if (quantity.signum() == 0) return null
            val leg = if (filled(Role.FEE_ASSET)) legOf(text(Role.FEE_ASSET).uppercase(Locale.ROOT)) else quote
            return Amount(leg, quantity.toDouble())
        }

        private fun idOf(): String? = columns.of(Role.ID)?.let { cells.getOrNull(it) }?.trim()?.ifEmpty { null }

        private fun number(role: Role): BigDecimal {
            val text = text(role)
            return numbers.of(text)?.abs() ?: throw Skip(RowProblem.NotANumber(role, text))
        }

        private fun filled(role: Role): Boolean = columns.of(role)?.let { cells.getOrNull(it) }.orEmpty().isNotBlank()

        private fun text(role: Role): String {
            val text = columns.of(role)?.let { cells.getOrNull(it) } ?: columns.fixed[role]
            return text.orEmpty().trim().ifEmpty { throw Skip(RowProblem.Empty(role)) }
        }
    }

    /** The row is not a trade, for [problem]. */
    private class Skip(val problem: RowProblem) : Exception(problem.toString())

    companion object {
        /** Between the parts of a key: a character no file's cell has. */
        private const val KEY_SEPARATOR = "\u0000"

        /** The side of a purchase, as the user gives it for every row of a file without a side. */
        const val BUY = "buy"

        /** The side of a sale, as the user gives it for every row of a file without a side. */
        const val SELL = "sell"

        private val BUYS = setOf(BUY, "b", "bought", "покупка", "купля", "купить", "куплено")
        private val SELLS = setOf(SELL, "s", "sold", "продажа", "продать", "продано")

        /** The columns whose cells are numbers. */
        private val NUMBERS = listOf(Role.QUANTITY, Role.PRICE, Role.TOTAL, Role.FEE)

        /**
         * The decimal mark of the numbers in [table] under [columns], as [FileNumbers.markOf] tells it; when no number
         * tells and either mark reads them alike, a comma for a file whose cells are parted by semicolons (as
         * spreadsheets save them where the comma is the mark), a point for any other. Null when the numbers disagree,
         * or when none tells and the mark changes one.
         */
        fun markOf(table: CsvTable, columns: Columns): Char? =
            FileNumbers.markOf(cellsOf(table, columns, NUMBERS), if (table.separator == ';') ',' else '.')

        /**
         * The order of day and month in [table]'s dates, as [FileDates.orderOf] tells it; day first when none does and
         * either order gives each date the same day. Null when the dates disagree, or when none tells and the order
         * changes a day.
         */
        fun orderOf(table: CsvTable, columns: Columns): Order? =
            FileDates.orderOf(cellsOf(table, columns, listOf(Role.TIME)), Order.DAY_FIRST)

        /**
         * The first number of [table] under [columns] that a point and a comma read differently (1,234; 1.5, read
         * only with a point), to ask the user about; null when the mark changes no number.
         */
        fun twoWayNumber(table: CsvTable, columns: Columns): String? {
            val point = FileNumbers('.')
            val comma = FileNumbers(',')
            return cellsOf(table, columns, NUMBERS).map { it.trim() }.firstOrNull { cell ->
                val byPoint = point.of(cell)
                val byComma = comma.of(cell)
                if (byPoint == null || byComma == null) byPoint != byComma else byPoint.compareTo(byComma) != 0
            }
        }

        /**
         * The first date of [table] that is another day day first than month first (03/04/2024; 25/03/2024, a day
         * only day first), to ask the user about; null when the order changes no day.
         */
        fun twoWayDate(table: CsvTable, columns: Columns): String? {
            val dayFirst = FileDates(ZoneOffset.UTC, Order.DAY_FIRST)
            val monthFirst = FileDates(ZoneOffset.UTC, Order.MONTH_FIRST)
            return cellsOf(table, columns, listOf(Role.TIME)).map { it.trim() }
                .firstOrNull { dayFirst.dayOf(it) != monthFirst.dayOf(it) }
        }

        private fun cellsOf(table: CsvTable, columns: Columns, roles: List<Role>): List<String> {
            val at = roles.mapNotNull { columns.of(it) }
            return table.rows.drop(columns.header + 1).flatMap { cells -> at.mapNotNull { cells.getOrNull(it) } }
        }
    }
}
