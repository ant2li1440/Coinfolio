package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.CsvTable
import com.coinfolio.portfolio.data.imports.LeftOut
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.data.imports.Role
import com.coinfolio.portfolio.data.imports.RowProblem
import com.coinfolio.portfolio.data.imports.Ticker
import com.coinfolio.portfolio.data.imports.TradeFile

/**
 * The words a trades file is shown in before anything is written (TradeFileReader's result), in the language the app
 * shows: what the file adds, and the rows it leaves out by reason with the lines of the file they are on; or why the
 * file could not be read. No amount is said, so nothing here needs hiding while amounts are hidden.
 */
internal class TradePreview(private val context: Context) {
    /** True when [file] adds nothing to the portfolio. */
    fun addsNothing(file: TradeFile.Planned): Boolean = file.plan.purchases.isEmpty() && file.plan.operations.isEmpty()

    /** The title of the question about [file]. */
    fun title(file: TradeFile.Planned): String =
        text(if (addsNothing(file)) R.string.trades_nothing_new else R.string.trades_question)

    /**
     * What [file] adds and the new coins it brings, how many of its rows the portfolio has already, then the rows left
     * out, one line for each reason in the order the file first gives it, with the lines of the file it is on; last,
     * that the columns are those the user said for a file named the same, when they are.
     */
    fun message(file: TradeFile.Planned): String {
        val plan = file.plan
        val said = mutableListOf<String>()
        if (!addsNothing(file)) said += text(R.string.trades_adds, plan.purchases.size, plan.operations.size)
        if (plan.assets.isNotEmpty()) said += text(R.string.trades_new_coins, plan.assets.joinToString { it.symbol })
        val known = plan.leftOut.count { it is LeftOut.Known }
        if (known > 0) said += text(R.string.trades_known, known)
        val reasons = LinkedHashMap<String, MutableList<Int>>()
        for (row in plan.leftOut) {
            val reason = reason(row, file.problems) ?: continue
            reasons.getOrPut(reason) { mutableListOf() } += file.lineOf(row)
        }
        if (reasons.isNotEmpty()) {
            if (said.isNotEmpty()) said += ""
            said += text(R.string.trades_left_out)
            reasons.forEach { (reason, lines) -> said += text(R.string.trades_reason_lines, reason, lines(lines)) }
        }
        if (!addsNothing(file)) {
            said += ""
            said += text(R.string.trades_will_add)
        }
        if (file.recalled) {
            if (said.isNotEmpty()) said += ""
            said += text(R.string.trades_columns_recalled)
        }
        return said.joinToString("\n")
    }

    /** Why [file] could not be made into records; null when it could ([TradeFile.Planned]). */
    fun problem(file: TradeFile): String? = when (file) {
        is TradeFile.NotATable -> when (file.problem) {
            CsvTable.Problem.TOO_LARGE -> text(R.string.trades_too_large)
            CsvTable.Problem.TOO_MANY_ROWS -> text(R.string.trades_too_many_rows)
            CsvTable.Problem.OPEN_QUOTE -> text(R.string.trades_open_quote, file.line)
        }
        is TradeFile.NoColumns -> file.columns
            ?.let { columns -> text(R.string.trades_missing_columns, columns.missing().joinToString { role(it) }) }
            ?: text(R.string.trades_no_header)
        is TradeFile.Unclear -> listOfNotNull(
            text(R.string.trades_unclear_mark).takeIf { file.mark == null },
            text(R.string.trades_unclear_order).takeIf { file.order == null },
        ).joinToString(" ")
        is TradeFile.Planned -> null
    }

    /**
     * Why [row] was left out; a price not found says why, from [problems], when its source told. Null for a row the
     * portfolio has already: those are counted, not listed.
     */
    private fun reason(row: LeftOut, problems: Map<Leg, String>): String? = when (row) {
        is LeftOut.NotATrade -> reason(row.problem)
        is LeftOut.Unpriced -> problems[row.leg]
            ?.let { text(R.string.trades_unpriced_why, name(row.leg), it) }
            ?: text(R.string.trades_unpriced, name(row.leg))
        is LeftOut.Invalid -> row.reason?.let { text(R.string.trades_invalid_why, it) } ?: text(R.string.trades_invalid)
        is LeftOut.NoCoin -> text(R.string.trades_no_coin)
        is LeftOut.Known -> null
    }

    private fun reason(problem: RowProblem): String = when (problem) {
        is RowProblem.NotATrade -> text(R.string.trades_not_a_trade)
        is RowProblem.Unmatched -> when (val ticker = problem.ticker) {
            is Ticker.Unknown -> text(R.string.trades_unknown_coin, ticker.symbol)
            is Ticker.Ambiguous -> text(R.string.trades_ambiguous_coin, ticker.symbol)
            is Ticker.Known -> text(R.string.trades_unreadable)
        }
        is RowProblem.Empty, is RowProblem.NotANumber, is RowProblem.NotADate, is RowProblem.NotAPair ->
            text(R.string.trades_unreadable)
    }

    /** «строка 4», «строки 4, 6, 9»; past [MAX_LINES] lines, how many more there are. */
    private fun lines(lines: List<Int>): String {
        val shown = lines.take(MAX_LINES).joinToString(", ")
        val more = lines.size - MAX_LINES
        val listed = if (more > 0) text(R.string.trades_lines_more, shown, more) else shown
        return text(if (lines.size == 1) R.string.trades_line else R.string.trades_lines, listed)
    }

    private fun name(leg: Leg): String = when (leg) {
        is Leg.Money -> leg.code
        is Leg.Coin -> leg.symbol
        Leg.Usd -> "USD"
    }

    /** What a column of [role] holds, as the user would call it: «дата и время», «цена». */
    fun role(role: Role): String = text(
        when (role) {
            Role.TIME -> R.string.trades_role_time
            Role.PAIR -> R.string.trades_role_pair
            Role.BASE -> R.string.trades_role_base
            Role.QUOTE -> R.string.trades_role_quote
            Role.SIDE -> R.string.trades_role_side
            Role.QUANTITY -> R.string.trades_role_quantity
            Role.PRICE -> R.string.trades_role_price
            Role.TOTAL -> R.string.trades_role_total
            Role.FEE -> R.string.trades_role_fee
            Role.FEE_ASSET -> R.string.trades_role_fee_asset
            Role.ID -> R.string.trades_role_id
        },
    )

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    companion object {
        /** The lines of a reason listed at most; the rest are counted. */
        const val MAX_LINES = 10
    }
}
