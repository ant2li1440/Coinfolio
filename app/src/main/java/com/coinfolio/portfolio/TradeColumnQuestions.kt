package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.Columns
import com.coinfolio.portfolio.data.imports.CsvTable
import com.coinfolio.portfolio.data.imports.FileChoices
import com.coinfolio.portfolio.data.imports.Role
import com.coinfolio.portfolio.data.imports.TradeRows

/**
 * The columns a trades file names but the app does not know, asked of the user one question after another: for
 * each thing the rows still need ([Columns.missing]), which of the columns holding nothing yet holds it. Each answer
 * names a column and the first value in it. A column given for the market or the price is asked about once more: a
 * pair or only the coin, a price or the total. For the side and the currency of the trades, the user may say instead
 * what every row holds: all purchases or all sales, every price in dollars or in another currency. When no row of the
 * file names columns the app knows, which row names them, or that none does, is asked first. A column read wrong is
 * corrected the same way ([change]), any column of the file offered. «Отмена» leaves the file unread. The questions
 * are lists made by [question]. TradeFileFlowTest, TradeColumnFlowTest, TradeWholeFileFlowTest and
 * TradeColumnReviewFlowTest pin them.
 */
internal class TradeColumnQuestions(
    private val context: Context,
    private val question: () -> KitDialog.Builder,
) {
    /**
     * Asks which columns of [table] hold what [columns] still miss and gives [answered] what the user said, added to
     * [choices]; gives [unanswerable] the columns as they are when no column is left and something they miss can only
     * be in a column.
     */
    fun ask(
        table: CsvTable,
        columns: Columns,
        choices: FileChoices,
        answered: (FileChoices) -> Unit,
        unanswerable: (Columns) -> Unit,
    ) {
        val missing = columns.missing()
        val free = columns.free(table)
        when {
            missing.isEmpty() -> answered(choices.copy(columns = columns))
            free.isEmpty() && missing.any { it !in VALUES } -> unanswerable(columns)
            else -> askFor(missing.first(), table, columns, free) { said ->
                ask(table, said, choices, answered, unanswerable)
            }
        }
    }

    /**
     * Which column of [table] holds [role] instead of what [columns] say, any of them, or what every row holds, or
     * that none does when the file is read without it (a fee, the number of a trade); gives [answered] [columns] with
     * the answer. The coin is asked about as the market is: a pair, or only the coin.
     */
    fun change(table: CsvTable, columns: Columns, role: Role, answered: (Columns) -> Unit) =
        askFor(if (role == Role.BASE) Role.PAIR else role, table, columns, columns.all(table), answered)

    /**
     * Which of [table]'s first rows names its columns, or that none does; gives [answered] the columns that row names,
     * with the roles of the names known here, or none named. Gives [unanswerable] nothing when [table] has no row.
     */
    fun askNames(table: CsvTable, answered: (Columns) -> Unit, unanswerable: () -> Unit) {
        val rows = table.rows.indices.take(ROWS_SHOWN)
        if (rows.isEmpty()) return unanswerable()
        val labels = rows.map { at -> text(R.string.trades_names_row, table.lineOf(at), shown(table.rows[at])) }
        list(text(R.string.trades_names_question), labels + text(R.string.trades_names_none)) { which ->
            answered(rows.getOrNull(which)?.let { Columns.namedIn(table, it) } ?: Columns.UNNAMED)
        }
    }

    /**
     * Which of [offered], columns of [table], holds [role], or, for a role every row may share ([VALUES]), what every
     * row holds, or, for a role the file is read without, none; gives [answered] [columns] with the answer.
     */
    private fun askFor(role: Role, table: CsvTable, columns: Columns, offered: List<Int>, answered: (Columns) -> Unit) {
        val names = columns.names(table)
        val title = when (role) {
            Role.PAIR -> text(R.string.trades_pair_question)
            Role.QUOTE -> text(R.string.trades_quote_question)
            Role.SIDE -> text(R.string.trades_side_question)
            Role.PRICE -> text(R.string.trades_price_question)
            else -> text(R.string.trades_column_question, TradePreview(context).role(role))
        }
        val labels = offered.map { column ->
            val name = nameOf(names, column)
            columns.sample(table, column)?.let { "$name: $it" } ?: name
        }
        val values = VALUES[role].orEmpty()
        val none = role in columns.roles && columns.with(role, null).missing().isEmpty()
        val nothing = if (none) listOf(text(R.string.trades_column_none)) else emptyList()
        list(title, labels + values.map { text(it.label) } + nothing) { which ->
            val column = offered.getOrNull(which)
            val value = values.getOrNull(which - offered.size)
            when {
                column != null -> given(role, column, names, columns, answered)
                value != null -> fix(role, value, columns, answered)
                else -> answered(columns.with(role, null))
            }
        }
    }

    /**
     * Gives [answered] [columns] with [role] in [column], named in [names]; a column that may hold either of two roles
     * ([KINDS]) is asked about once more.
     */
    private fun given(role: Role, column: Int, names: List<String>, columns: Columns, answered: (Columns) -> Unit) {
        val kinds = KINDS[role] ?: return answered(columns.with(role, column))
        val what = text(R.string.trades_column_what, nameOf(names, column))
        list(what, kinds.map { text(it.second) }) { kind -> answered(columns.with(kinds[kind].first, column)) }
    }

    /** Gives [answered] [columns] with [role] [value] in every row; a value of none is a currency the user chooses. */
    private fun fix(role: Role, value: Value, columns: Columns, answered: (Columns) -> Unit) {
        val fixed = value.value ?: return askCurrency { code -> answered(columns.fixing(role, code)) }
        answered(columns.fixing(role, fixed))
    }

    /**
     * Which currency, other than dollars, every price of the file is in, the phone's country's first
     * ([PurchaseForm.currencies]); gives [chosen] its code.
     */
    private fun askCurrency(chosen: (String) -> Unit) {
        val codes = PurchaseForm.currencies(LocalCurrency.of(context)).filter { it != USD }
        list(text(R.string.trades_currency_question), codes.map { PurchaseForm.currencyRow(it) }) { which ->
            chosen(codes[which])
        }
    }

    /** What the file calls [column] in [names]; its number when the file leaves it unnamed. */
    fun nameOf(names: List<String>, column: Int): String =
        names.getOrNull(column)?.trim()?.takeIf { it.isNotEmpty() } ?: text(R.string.trades_column_unnamed, column + 1)

    /** A question titled [title] whose answers are [rows]; a tap on one tells [answered] which, «Отмена» nothing. */
    private fun list(title: String, rows: List<String>, answered: (Int) -> Unit) {
        question().setTitle(title)
            .setItems(rows.toTypedArray()) { _, which -> answered(which) }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    /** An answer saying what every row holds, in no column: [value], or, when null, a currency the user chooses. */
    private class Value(@StringRes val label: Int, val value: String?)

    private companion object {
        const val USD = "USD"

        /** What every row may hold instead of a column, for the roles a file may leave out, in the answers' order. */
        val VALUES: Map<Role, List<Value>> = mapOf(
            Role.QUOTE to listOf(Value(R.string.trades_quote_usd, USD), Value(R.string.trades_quote_other, null)),
            Role.SIDE to listOf(
                Value(R.string.trades_side_buys, TradeRows.BUY),
                Value(R.string.trades_side_sells, TradeRows.SELL),
            ),
        )

        /** How many of a file's first rows are offered as the names of its columns. */
        const val ROWS_SHOWN = 8

        /** How many letters of a row are shown at most; a longer row is cut with «…». */
        const val ROW_SHOWN = 60

        /** The values of [cells], trimmed, those holding something, cut to [ROW_SHOWN] letters. */
        fun shown(cells: List<String>): String {
            val row = cells.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            return if (row.length <= ROW_SHOWN) row else row.take(ROW_SHOWN - 1).trimEnd(' ', ',') + "\u2026"
        }

        /** What a column given for a role may hold instead, asked about once it is given, in the answers' order. */
        val KINDS: Map<Role, List<Pair<Role, Int>>> = mapOf(
            Role.PAIR to listOf(Role.PAIR to R.string.trades_column_pair, Role.BASE to R.string.trades_column_base),
            Role.PRICE to listOf(
                Role.PRICE to R.string.trades_column_price,
                Role.TOTAL to R.string.trades_column_total,
            ),
        )
    }
}
