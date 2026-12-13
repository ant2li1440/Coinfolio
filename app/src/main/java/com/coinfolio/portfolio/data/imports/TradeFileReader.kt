package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.imports.FileDates.Order
import com.coinfolio.portfolio.domain.Portfolio
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the user said about a trades file the app could not read by itself; what is not said, the file tells. The
 * trades in the tickers of [left] stay left out, as when nothing is said, but the user is not asked about them again.
 * [names] are the names, by id, of the coins the user found by a search: the coins the import adds get them.
 */
data class FileChoices(
    val columns: Columns? = null,
    val mark: Char? = null,
    val order: Order? = null,
    val coins: Map<String, Leg> = emptyMap(),
    val left: Set<String> = emptySet(),
    val names: Map<String, String> = emptyMap(),
)

/** What a trades file came to, before anything is written. */
sealed class TradeFile {
    /** The text is not a table: [problem], at [line] (0 when it is about the whole text). */
    data class NotATable(val problem: CsvTable.Problem, val line: Int) : TradeFile()

    /** No row of [table] names the columns of trades ([columns] null), or the one that does lacks some. */
    data class NoColumns(val table: CsvTable, val columns: Columns?) : TradeFile()

    /**
     * The file does not tell its decimal mark ([mark] null) or the order of day and month in its dates ([order] null):
     * its numbers or dates disagree, or can be read either way into different ones.
     */
    data class Unclear(val table: CsvTable, val columns: Columns, val mark: Char?, val order: Order?) : TradeFile()

    /**
     * What the file adds ([plan]), and why prices of a coin or currency were not all found ([problems]); [table] is
     * the file's, for the lines its rows are on, and [columns] what its columns were read as, for the user to correct;
     * [recalled] when they are those kept for a file named the same ([ColumnMemory]).
     */
    data class Planned(
        val plan: ImportPlan,
        val problems: Map<Leg, String>,
        val table: CsvTable,
        val columns: Columns,
        val recalled: Boolean = false,
    ) : TradeFile() {
        /** The line of the file that [row] is on (from 1), as the user sees it there. */
        fun lineOf(row: LeftOut): Int = table.lineOf(row.line)

        /** The tickers whose rows are left out until the user says which coin they are, each once, in file order. */
        fun unmatched(): List<Ticker> = plan.leftOut
            .mapNotNull { ((it as? LeftOut.NotATrade)?.problem as? RowProblem.Unmatched)?.ticker }
            .distinct()
    }
}

/**
 * A trades file read into what it would add to the portfolio, step by step: the text into a table (CsvTable), the
 * table's names into columns (Columns), its numbers and dates by the mark and order they are written in, its rows into
 * trades (TradeRows) with the coins the user keeps ([read]'s own), the USD prices the trades need ([prices]), and the
 * trades into the records the portfolio lacks (TradeImport). Days are the user's, in [zone]; sales carry [note]. A coin
 * the user keeps is never added again.
 *
 * What the user said ([FileChoices]) is taken over what the file tells; then the columns the user said for a file
 * named the same ([recall], ColumnMemory), then the app's own guess. Nothing is written here.
 */
class TradeFileReader(
    private val prices: ImportPrices,
    private val zone: ZoneId,
    private val note: String,
    private val recall: (CsvTable) -> Columns? = { null },
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    /** What [text] would add to [ledger], whose user keeps the coins [own] (theirs and the app's they hold). */
    suspend fun read(
        text: String,
        own: List<Portfolio.Asset>,
        ledger: Ledger,
        choices: FileChoices = FileChoices(),
    ): TradeFile {
        val table = try {
            withContext(work) { CsvTable.parse(text) }
        } catch (malformed: CsvTable.Malformed) {
            return TradeFile.NotATable(malformed.problem, malformed.line)
        }
        val recalled = if (choices.columns == null) recall(table) else null
        val columns = choices.columns ?: recalled ?: Columns.guess(table)
        val mark = columns?.let { choices.mark ?: TradeRows.markOf(table, it) }
        val order = columns?.let { choices.order ?: TradeRows.orderOf(table, it) }
        return when {
            columns == null || columns.missing().isNotEmpty() -> TradeFile.NoColumns(table, columns)
            mark == null || order == null -> TradeFile.Unclear(table, columns, mark, order)
            else -> planned(
                table,
                columns,
                TradeRows(table, columns, Tickers(own), FileNumbers(mark), FileDates(zone, order), choices.coins),
                Ledger(ledger.purchases, ledger.operations, ledger.coins + own.map { it.id }),
                choices.names,
            ).copy(recalled = recalled != null)
        }
    }

    private suspend fun planned(
        table: CsvTable,
        columns: Columns,
        trades: TradeRows,
        ledger: Ledger,
        names: Map<String, String>,
    ): TradeFile.Planned {
        val rows = withContext(work) { trades.read() }
        val found = prices.find(TradeImport.pricesNeeded(rows))
        val records = TradeRecords(TradeImport.SOURCE, note, found)
        val plan = withContext(work) { TradeImport.plan(rows, records, ledger, names) }
        return TradeFile.Planned(plan, found.problems, table, columns)
    }
}
