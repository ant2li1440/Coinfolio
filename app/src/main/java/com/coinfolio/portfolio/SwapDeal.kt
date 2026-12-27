package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import com.coinfolio.portfolio.SwapQuote.State
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitLineText

/**
 * A number of the swap form in its [field]: typed ([byHand]) or worked out from the others. One erased is worked out
 * again, but not under the user's hands: it stays empty while the cursor is in it ([left]), so that another number
 * can be typed in its place. [flag] keeps whether it is typed (FormMemory).
 */
internal class SwapNumber(val field: KitFieldState, private val flag: BooleanArray) {
    private var filling = false

    /** Emptied by the user, whose cursor is still in it. */
    var left = false
        private set

    var byHand: Boolean
        get() = flag[0]
        set(value) {
            flag[0] = value
        }

    /** What the field holds; NaN when it is no number. */
    val typed: Double get() = SwapPrice.number(this.field)

    /** [heard] is told of each edit by hand, once this number knows of it, and whether it was typed before. */
    fun hear(heard: (Boolean) -> Unit) {
        field.hear {
            if (filling) return@hear
            val before = byHand
            byHand = it.isNotEmpty()
            left = it.isEmpty() && field.hasCursor
            heard(before)
        }
        field.cursorMoved = { here ->
            if (!here && left) {
                left = false
                heard(byHand)
            }
        }
    }

    /** Shows [text], worked out from the others, unless the number is the user's. */
    fun put(text: String) {
        if (byHand || left || field.text == text) return
        filling = true
        try {
            field.fill(text)
        } finally {
            filling = false
        }
    }
}

/**
 * The numbers of the swap form, which follow one another: the coins given, the value of the deal, the price of the
 * coin received and how many of them. What the user types stays, and the rest is worked out from it and from the prices
 * of both coins on the day of the swap ([SwapQuote]): the value is the coins given at their price or, with none
 * typed, the coins received at theirs; the coins given are then the value at theirs. Of the price and the coins
 * received the one typed last stays, the other coming from the value, unless the value itself comes from the two.
 * [priceNote] and [valueNote] say under the fields where the price and the value come from.
 */
internal class SwapDeal(
    private val activity: Activity,
    host: OperationForms.Host,
    kept: FormMemory.Form,
    private val gives: Portfolio.Asset,
    private val date: KitFieldState,
) {
    val given = number(kept, "given")
    val price = number(kept, "price")
    val received = number(kept, "received")
    val value = number(kept, "value")
    val priceNote = KitLineText()
    val valueNote = KitLineText()

    /** The coin received; null until it is chosen. */
    var gets: Portfolio.Asset? = null

    /** Runs once the numbers have been worked out anew. */
    var changed: Runnable = Runnable {}
    private val giving = SwapQuote(activity, host, ::update)
    private val getting = SwapQuote(activity, host, ::update)

    init {
        date.hear { update() }
        given.hear { update() }
        value.hear {
            if (value.byHand && price.byHand && received.byHand) price.byHand = false
            update()
        }
        price.hear { before -> typedLast(price, received, before) }
        received.hear { before -> typedLast(received, price, before) }
    }

    private fun number(kept: FormMemory.Form, name: String): SwapNumber {
        val field = kept.field(name, "")
        return SwapNumber(field, kept.flag("${name}TypedOver", field.text.isNotEmpty() && name == "given"))
    }

    /** The form [dialog] the numbers are in. */
    fun shownIn(dialog: Dialog) {
        giving.shownIn = dialog
        getting.shownIn = dialog
    }

    /** The value is known without the coins received: it is typed, or the coins given are, their price not lost. */
    private val valued get() = value.byHand || given.byHand && giving.state != State.FAILED

    /** The price of the coin received is not the day's: it is typed, or it is the deal's own. */
    private val priced get() = price.byHand || received.byHand && valued

    /** [last], the price or the coins received, is typed: [other] is not kept with it when the value fixes it. */
    private fun typedLast(last: SwapNumber, other: SwapNumber, before: Boolean) {
        if (last.byHand && !before && valued) other.byHand = false
        update()
    }

    /** Works out anew what is not typed. */
    fun update() {
        if (value.byHand && given.byHand) giving.forget() else giving.follow(gives, date)
        followPrice()
        val worth = worth()
        value.put(SwapPrice.cents(worth))
        if (!given.byHand) given.put(SwapPrice.coins(worth, giving.usd))
        // The value's own cents, as its field shows it, once it is there.
        val deal = if (value.field.text.isEmpty()) worth else value.typed
        if (!received.byHand) {
            received.put(SwapPrice.coins(deal, if (price.left) getting.usd else price.typed))
        } else if (valued) {
            price.put(SwapPrice.digits(deal / received.typed))
        }
        priceNote.setText(saidOfPrice())
        valueNote.setText(saidOfValue())
        changed.run()
    }

    /** The price of the coin received follows the day, unless it is typed or is the deal's own. */
    private fun followPrice() {
        val coin = gets
        if (coin == null || priced) {
            getting.forget()
            if (coin == null && !received.byHand) price.put("")
            return
        }
        getting.follow(coin, date)
        price.put(SwapPrice.digits(getting.usd))
    }

    /** What the deal is worth, in USD; NaN while that is not known. */
    private fun worth(): Double = when {
        value.byHand -> value.typed
        price.byHand && received.byHand -> received.typed * price.typed
        given.byHand && valued -> given.typed * giving.usd
        received.byHand -> received.typed * if (price.left) getting.usd else price.typed
        else -> Double.NaN
    }

    private fun saidOfPrice(): String {
        val coin = gets?.symbol
        return when {
            price.byHand -> text(R.string.swap_price_typed)
            received.byHand && valued -> text(R.string.swap_price_of_deal)
            coin == null -> text(R.string.swap_price_needs_coin)
            getting.state == State.NOW -> text(R.string.swap_price_now, coin)
            getting.state == State.LOOKING -> text(R.string.swap_price_looking, coin, getting.day)
            getting.state == State.FOUND -> text(R.string.swap_price_found, coin, getting.day)
            getting.state == State.FAILED -> text(R.string.swap_price_failed, coin, getting.day)
            else -> text(R.string.swap_price_needs_date)
        }
    }

    private fun saidOfValue(): String = when {
        // Whatever else is typed, the coins given are the user's to type when their price is not known.
        !given.byHand && giving.state == State.FAILED -> text(R.string.swap_given_failed, gives.symbol, giving.day)
        value.byHand -> text(R.string.swap_value_typed)
        received.byHand && (price.byHand || !valued) -> text(R.string.swap_value_of_received)
        giving.state == State.NOW -> text(R.string.swap_value_now, gives.symbol)
        giving.state == State.LOOKING -> text(R.string.swap_price_looking, gives.symbol, giving.day)
        giving.state == State.FOUND -> text(R.string.swap_value_found, gives.symbol, giving.day)
        giving.state == State.FAILED -> text(R.string.swap_value_failed, gives.symbol, giving.day)
        else -> text(R.string.swap_value_needs_date)
    }

    private fun text(id: Int, vararg args: Any): String = Texts.get(activity, id, *args)
}
