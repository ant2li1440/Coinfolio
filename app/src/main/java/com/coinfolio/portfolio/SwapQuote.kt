package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitFieldState
import java.time.LocalDate

/**
 * The price of one of a swap's coins on the day of the swap ([follow]): today's is the coin's quote, when the portfolio
 * has one; any other day's is the close of that day, looked up once for each coin and day (DayPriceSearch). [answered]
 * runs when a price looked up comes, or is known not to.
 */
internal class SwapQuote(
    private val activity: Activity,
    private val host: OperationForms.Host,
    private val answered: Runnable,
) {
    /** What is known of the price. */
    enum class State { NONE, NO_DATE, NOW, LOOKING, FOUND, FAILED }

    var state = State.NONE
        private set

    /** USD for one coin; NaN while it is not known. */
    var usd = Double.NaN
        private set

    /** The day of the price ([state] says whether it is asked for or known), as the app writes a day. */
    var day = ""
        private set

    /** The coin and the day of the price asked for last: an answer for any other comes too late. */
    private var asked: String? = null

    /** The form the price is in: an answer that comes after it closed changes nothing. */
    var shownIn: Dialog? = null

    /** The price is not followed: an answer still to come changes nothing, and it is asked for again later. */
    fun forget() = set(State.NONE, null)

    /** The price of [coin] on the day typed in [date]. A coin and a day asked for already are not asked for again. */
    fun follow(coin: Portfolio.Asset, date: KitFieldState) {
        val on = dayOf(date) ?: return set(State.NO_DATE, null)
        val key = "${coin.id} $on"
        if (key == asked) return
        val quote = if (on.isBefore(LocalDate.now())) null else host.quote(coin.id)
        if (quote != null && quote > 0 && quote.isFinite()) set(State.NOW, key, quote) else lookUp(coin, on, key)
    }

    /** Asks for the close of [coin] on the day [on], as [key]. */
    private fun lookUp(coin: Portfolio.Asset, on: LocalDate, key: String) {
        set(State.LOOKING, key)
        day = Portfolio.displayDate(on.toString())
        AppContainer.of(activity).dayPrices.priceIn(host.sessionScope(), coin.id, on) { price ->
            if (key != asked || shownIn?.isShowing == false) return@priceIn
            if (price == null) {
                set(State.FAILED, key)
            } else {
                set(State.FOUND, key, price.usd)
                day = Portfolio.displayDate(price.day.toString())
            }
            answered.run()
        }
    }

    private fun set(state: State, asked: String?, usd: Double = Double.NaN) {
        this.state = state
        this.asked = asked
        this.usd = usd
    }

    private fun dayOf(date: KitFieldState): LocalDate? = try {
        LocalDate.parse(FormParts.date(date))
    } catch (ignored: IllegalArgumentException) {
        null
    }
}
