package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.FileChoices
import com.coinfolio.portfolio.data.imports.FileDates
import com.coinfolio.portfolio.data.imports.FileDates.Order
import com.coinfolio.portfolio.data.imports.TradeFile
import com.coinfolio.portfolio.data.imports.TradeRows
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What a trades file leaves unclear, asked of the user one question after another: what separates the fraction in its
 * numbers, then which comes first in its dates. Each question shows a number or date of the file that the answer
 * changes, and each date answer the day it makes of it, in [zone]; «Отмена» leaves the file unread. The questions are
 * lists made by [question]. TradeFileFlowTest pins them.
 */
internal class TradeFileQuestions(
    private val context: Context,
    private val zone: ZoneId,
    private val question: () -> KitDialog.Builder,
) {
    /** Asks what [file] leaves unclear and gives [answered] what the user said, added to [choices]. */
    fun ask(file: TradeFile.Unclear, choices: FileChoices, answered: (FileChoices) -> Unit) {
        val order = { said: FileChoices -> if (file.order == null) askOrder(file, said, answered) else answered(said) }
        if (file.mark == null) askMark(file) { mark -> order(choices.copy(mark = mark)) } else order(choices)
    }

    private fun askMark(file: TradeFile.Unclear, answered: (Char) -> Unit) {
        val example = TradeRows.twoWayNumber(file.table, file.columns)
        list(
            titled(example?.let { text(R.string.trades_example_number, it) }, text(R.string.trades_mark_question)),
            listOf(text(R.string.trades_mark_point), text(R.string.trades_mark_comma)),
        ) { which -> answered(MARKS[which]) }
    }

    private fun askOrder(file: TradeFile.Unclear, choices: FileChoices, answered: (FileChoices) -> Unit) {
        val example = TradeRows.twoWayDate(file.table, file.columns)
        val labels = listOf(text(R.string.trades_order_day), text(R.string.trades_order_month))
        list(
            titled(example?.let { text(R.string.trades_example_date, it) }, text(R.string.trades_order_question)),
            ORDERS.zip(labels) { order, label -> if (example == null) label else "$label: ${dayOf(example, order)}" },
        ) { which -> answered(choices.copy(order = ORDERS[which])) }
    }

    /** The day [date] is in [order], as the app writes a day in words; or that it is no day. */
    private fun dayOf(date: String, order: Order): String = FileDates(zone, order).dayOf(date)
        ?.let { LocalDate.parse(it).format(DAY.withLocale(Texts.locale())) }
        ?: text(R.string.trades_no_such_date)

    private fun titled(example: String?, question: String): String =
        if (example == null) question else "$example $question"

    /** A question titled [title] whose answers are [rows]; a tap on one tells [answered] which, «Отмена» nothing. */
    private fun list(title: String, rows: List<String>, answered: (Int) -> Unit) {
        question().setTitle(title)
            .setItems(rows.toTypedArray()) { _, which -> answered(which) }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        /** The marks the answers about numbers stand for, in their order. */
        val MARKS = listOf('.', ',')

        /** The orders the answers about dates stand for, in their order. */
        val ORDERS = listOf(Order.DAY_FIRST, Order.MONTH_FIRST)

        /** A day in words: 3 апреля 2024, 3 April 2024. */
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy")
    }
}
