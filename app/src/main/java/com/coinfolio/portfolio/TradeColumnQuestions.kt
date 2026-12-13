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
 * pair or only the coin, a price or the total. «Отмена» leaves the file unread. The questions are lists made by
 * [question]. TradeFileFlowTest pins them.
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

    /** Which of [free], columns of [table], holds [role]; gives [answered] [columns] with the answer. */
    private fun askFor(role: Role, table: CsvTable, columns: Columns, free: List<Int>, answered: (Columns) -> Unit) {
        val names = table.rows[columns.header]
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
