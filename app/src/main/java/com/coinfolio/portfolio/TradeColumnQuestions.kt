package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.Columns
import com.coinfolio.portfolio.data.imports.CsvTable
import com.coinfolio.portfolio.data.imports.FileChoices
import com.coinfolio.portfolio.data.imports.Role

/**
 * The columns a trades file names but the app does not know, asked of the user one question after another: for
 * each thing the rows still need ([Columns.missing]), which of the columns holding nothing yet holds it. Each answer
 * names a column and the first value in it. A column given for the market or the price is asked about once more: a
 * pair or only the coin, a price or the total. When no row of the file names columns the app knows, which row names
 * them, or that none does, is asked first. «Отмена» leaves the file unread. The questions are lists made by
 * [question]. TradeFileFlowTest and TradeColumnFlowTest pin them.
 */
internal class TradeColumnQuestions(
    private val context: Context,
    private val question: () -> KitDialog.Builder,
) {
    /**
     * Asks which columns of [table] hold what [columns] still miss and gives [answered] what the user said, added to
     * [choices]; gives [unanswerable] the columns as they are when no column is left for what they miss.
     */
    fun ask(
        table: CsvTable,
        columns: Columns,
        choices: FileChoices,
        answered: (FileChoices) -> Unit,
        unanswerable: (Columns) -> Unit,
    ) {
        val role = columns.missing().firstOrNull()
        val free = columns.free(table)
        when {
            role == null -> answered(choices.copy(columns = columns))
            free.isEmpty() -> unanswerable(columns)
            else -> askFor(role, table, columns, free) { said -> ask(table, said, choices, answered, unanswerable) }
        }
    }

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

    /** Which of [free], columns of [table], holds [role]; gives [answered] [columns] with the answer. */
    private fun askFor(role: Role, table: CsvTable, columns: Columns, free: List<Int>, answered: (Columns) -> Unit) {
        val names = columns.names(table)
        val title = when (role) {
            Role.PAIR -> text(R.string.trades_pair_question)
            Role.PRICE -> text(R.string.trades_price_question)
            else -> text(R.string.trades_column_question, TradePreview(context).role(role))
        }
        val labels = free.map { column ->
            val name = nameOf(names, column)
            columns.sample(table, column)?.let { "$name: $it" } ?: name
        }
        list(title, labels) { which ->
            val column = free[which]
            val kinds = KINDS[role]
            if (kinds == null) {
                answered(columns.with(role, column))
            } else {
                val what = text(R.string.trades_column_what, nameOf(names, column))
                list(what, kinds.map { text(it.second) }) { kind -> answered(columns.with(kinds[kind].first, column)) }
            }
        }
    }

    /** What the file calls [column] in [names]; its number when the file leaves it unnamed. */
    private fun nameOf(names: List<String>, column: Int): String =
        names.getOrNull(column)?.trim()?.takeIf { it.isNotEmpty() } ?: text(R.string.trades_column_unnamed, column + 1)

    /** A question titled [title] whose answers are [rows]; a tap on one tells [answered] which, «Отмена» nothing. */
    private fun list(title: String, rows: List<String>, answered: (Int) -> Unit) {
        question().setTitle(title)
            .setItems(rows.toTypedArray()) { _, which -> answered(which) }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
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
