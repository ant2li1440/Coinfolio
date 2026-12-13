package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.FileChoices
import com.coinfolio.portfolio.data.imports.Ticker
import com.coinfolio.portfolio.data.imports.TradeFile

/**
 * The tickers of a trades file under which the user keeps several coins, asked about one after another: which of
 * those coins the file's ticker is, by name and id ([names]), or to leave its trades out. «Отмена» leaves the file
 * unread. The questions are lists made by [question]. TradeFileFlowTest pins them.
 */
internal class TradeCoinQuestions(
    private val context: Context,
    private val names: Map<String, String>,
    private val question: () -> KitDialog.Builder,
) {
    /** The tickers of [file] that are one of several coins the user keeps, and that [choices] do not leave out. */
    fun unasked(file: TradeFile.Planned, choices: FileChoices): List<Ticker.Ambiguous> =
        file.unmatched().filterIsInstance<Ticker.Ambiguous>().filter { it.symbol !in choices.left }

    /** Asks which coin each of [tickers] is and gives [answered] what the user said, added to [choices]. */
    fun ask(tickers: List<Ticker.Ambiguous>, choices: FileChoices, answered: (FileChoices) -> Unit) {
        val ticker = tickers.firstOrNull() ?: return answered(choices)
        val rows = ticker.coins.map { coin -> "${names[coin.id] ?: coin.id} (${coin.id})" } +
            text(R.string.trades_coin_leave_out, ticker.symbol)
        list(text(R.string.trades_coin_question, ticker.symbol), rows) { which ->
            val coin = ticker.coins.getOrNull(which)
            val said = if (coin == null) {
                choices.copy(left = choices.left + ticker.symbol)
            } else {
                choices.copy(coins = choices.coins + (ticker.symbol to coin))
            }
            ask(tickers.drop(1), said, answered)
        }
    }

    /** A question titled [title] whose answers are [rows]; a tap on one tells [answered] which, «Отмена» nothing. */
    private fun list(title: String, rows: List<String>, answered: (Int) -> Unit) {
        question().setTitle(title)
            .setItems(rows.toTypedArray()) { _, which -> answered(which) }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
