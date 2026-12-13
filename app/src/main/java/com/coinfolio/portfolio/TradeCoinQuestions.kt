package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.imports.FileChoices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.data.imports.Ticker
import com.coinfolio.portfolio.data.imports.TradeFile
import com.coinfolio.portfolio.domain.Portfolio
import java.util.Locale

/**
 * The tickers of a trades file the app cannot match to one coin, asked about one after another in the file's order:
 * - under which the user keeps several coins: which of them the ticker is, by name and id ([names]);
 * - that no coin the app knows has: which coin it is, among the coins [search] finds by the ticker (those with that
 *   very ticker first), searched again when the search fails.
 *
 * Every question can also leave the ticker's trades out; «Отмена» leaves the file unread. The questions are lists
 * made by [question]. TradeCoinFlowTest pins them.
 */
internal class TradeCoinQuestions(
    private val context: Context,
    private val names: Map<String, String>,
    private val search: (String, (List<Portfolio.Asset>?, String?) -> Unit) -> Unit,
    private val question: () -> KitDialog.Builder,
) {
    /** The tickers of [file] the user is to say the coin of, that [choices] do not leave out. */
    fun unasked(file: TradeFile.Planned, choices: FileChoices): List<Ticker> =
        file.unmatched().filter { symbolOf(it) !in choices.left }

    /** Asks which coin each of [tickers] is and gives [answered] what the user said, added to [choices]. */
    fun ask(tickers: List<Ticker>, choices: FileChoices, answered: (FileChoices) -> Unit) {
        val next = { said: FileChoices -> ask(tickers.drop(1), said, answered) }
        when (val ticker = tickers.firstOrNull()) {
            null -> answered(choices)
            is Ticker.Ambiguous -> choose(ticker, choices, next)
            is Ticker.Unknown -> find(ticker.symbol, choices, next)
            is Ticker.Known -> next(choices)
        }
    }

    /** Which of the user's coins under [ticker] it is. */
    private fun choose(ticker: Ticker.Ambiguous, choices: FileChoices, said: (FileChoices) -> Unit) {
        val symbol = ticker.symbol
        val rows = ticker.coins.map { coin -> "${names[coin.id] ?: coin.id} (${coin.id})" }
        offer(text(R.string.trades_coin_question, symbol), symbol, rows) { which ->
            said(
                if (which == null) {
                    leftOut(choices, symbol)
                } else {
                    choices.copy(coins = choices.coins + (symbol to ticker.coins[which]))
                },
            )
        }
    }

    /** Which of the coins found by [symbol] it is; nothing found or a failed search is said, with what is left. */
    private fun find(symbol: String, choices: FileChoices, said: (FileChoices) -> Unit) {
        search(symbol) { found, problem ->
            if (found.isNullOrEmpty()) {
                val title = if (found == null) {
                    text(R.string.trades_coin_search_failed, symbol, problem ?: text(R.string.coingecko_no_connection))
                } else {
                    text(R.string.trades_coin_not_found, symbol)
                }
                val again = if (found == null) listOf(text(R.string.trades_coin_search_again)) else emptyList()
                offer(title, symbol, again) { which ->
                    if (which == null) said(leftOut(choices, symbol)) else find(symbol, choices, said)
                }
            } else {
                pick(symbol, found, choices, said)
            }
        }
    }

    /** Which of [found] the ticker [symbol] is: those with that very ticker first, as the search gave them. */
    private fun pick(symbol: String, found: List<Portfolio.Asset>, choices: FileChoices, said: (FileChoices) -> Unit) {
        val coins = found.sortedBy { it.symbol.uppercase(Locale.ROOT) != symbol }
        val rows = coins.map { "${it.name} (${it.symbol}, ${it.id})" }
        offer(text(R.string.trades_coin_unknown_question, symbol), symbol, rows) { which ->
            val coin = which?.let { coins[it] }
            said(
                if (coin == null) {
                    leftOut(choices, symbol)
                } else {
                    choices.copy(
                        coins = choices.coins + (symbol to Leg.Coin(coin.id, symbol)),
                        names = choices.names + (coin.id to coin.name),
                    )
                },
            )
        }
    }

    /**
     * A question titled [title] whose answers are [rows] and, last, leaving [symbol]'s trades out: a tap on a row tells
     * [answered] which, on the last one null; «Отмена» tells nothing.
     */
    private fun offer(title: String, symbol: String, rows: List<String>, answered: (Int?) -> Unit) {
        question().setTitle(title)
            .setItems((rows + text(R.string.trades_coin_leave_out, symbol)).toTypedArray()) { _, which ->
                answered(which.takeIf { it < rows.size })
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)

    private companion object {
        fun symbolOf(ticker: Ticker): String? = when (ticker) {
            is Ticker.Ambiguous -> ticker.symbol
            is Ticker.Unknown -> ticker.symbol
            is Ticker.Known -> null
        }

        /** [choices] with the trades in [symbol] left out. */
        fun leftOut(choices: FileChoices, symbol: String) = choices.copy(left = choices.left + symbol)
    }
}
