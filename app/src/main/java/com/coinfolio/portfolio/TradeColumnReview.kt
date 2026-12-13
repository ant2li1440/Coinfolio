package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.Columns
import com.coinfolio.portfolio.data.imports.CsvTable
import com.coinfolio.portfolio.data.imports.Role
import com.coinfolio.portfolio.data.imports.TradeRows

/**
 * What a trades file's columns were read as, in a list the user may correct: a line for each thing a trade has, in the
 * order of [Role] (the market as the file gives it, a pair or the coin and its quote), with the column that holds it,
 * what every row holds, or «нет». A tap on a line asks which column holds it instead ([TradeColumnQuestions.change]);
 * «Назад» goes back. The list is made by [question]. TradeColumnReviewFlowTest pins it.
 */
internal class TradeColumnReview(
    private val context: Context,
    private val questions: TradeColumnQuestions,
    private val question: () -> KitDialog.Builder,
) {
    /** Shows what [columns] of [table] hold; gives [changed] the columns the user corrects, [back] the «Назад». */
    fun show(table: CsvTable, columns: Columns, changed: (Columns) -> Unit, back: () -> Unit) {
        val roles = linesOf(columns)
        val names = columns.names(table)
        val preview = TradePreview(context)
        val lines = roles.map { text(R.string.trades_columns_line, preview.role(it), held(columns, names, it)) }
        question().setTitle(text(R.string.trades_columns_title))
            .setItems(lines.toTypedArray()) { _, which -> questions.change(table, columns, roles[which], changed) }
            .setNegativeButton(text(R.string.back)) { _, _ -> back() }
            .show()
    }

    /** What holds [role] in [columns]: its column, named in [names], what every row holds, or nothing. */
    private fun held(columns: Columns, names: List<String>, role: Role): String {
        val column = columns.of(role)
        val value = columns.fixed[role]
        return when {
            column != null -> questions.nameOf(names, column)
            value == null -> text(R.string.trades_columns_none)
            role != Role.SIDE -> text(R.string.trades_columns_all_in, value)
            value == TradeRows.SELL -> text(R.string.trades_columns_all_sales)
            else -> text(R.string.trades_columns_all_purchases)
        }
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        /** The lines of the list: the market as [columns] have it, a pair or the coin and its quote, among the rest. */
        fun linesOf(columns: Columns): List<Role> {
            val market = if (columns.of(Role.PAIR) != null) listOf(Role.PAIR) else listOf(Role.BASE, Role.QUOTE)
            val rest = listOf(Role.SIDE, Role.QUANTITY, Role.PRICE, Role.TOTAL, Role.FEE, Role.FEE_ASSET, Role.ID)
            return listOf(Role.TIME) + market + rest
        }
    }
}
