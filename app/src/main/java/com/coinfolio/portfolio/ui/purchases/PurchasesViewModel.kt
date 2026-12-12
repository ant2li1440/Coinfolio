package com.coinfolio.portfolio.ui.purchases

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.ShownRecords
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One purchase as the table shows it; amounts are already formatted (or hidden), at the rate of the purchase's day. A
 * purchase paid in another currency shows its price and what was paid in that currency, as typed. [purchase] is the
 * stored one, for editing.
 */
data class PurchaseLine(
    val purchase: Portfolio.Purchase,
    val symbol: String,
    val date: String,
    val price: String,
    val quantity: String,
    val invested: String,
) {
    /** Read by TalkBack for the whole row, in the language the app shows. */
    fun description(context: Context): String =
        Texts.get(context, R.string.purchase_line_said, symbol, date, price, quantity, invested)
}

data class PurchasesUiState(val ready: Boolean, val newestFirst: Boolean, val lines: List<PurchaseLine>)

/** The purchases table: order (kept across process death) and the formatted rows. */
class PurchasesViewModel(private val saved: SavedStateHandle) : ViewModel() {
    private var purchases: List<Portfolio.Purchase> = emptyList()
    private var shown: List<Portfolio.Purchase> = emptyList()
    private var symbols: Map<String, String> = emptyMap()
    private var hidden = false
    private var ready = false

    private val mutable = MutableStateFlow(PurchasesUiState(false, newestFirst, emptyList()))
    val state: StateFlow<PurchasesUiState> = mutable.asStateFlow()

    val newestFirst: Boolean get() = saved[KEY_ORDER] ?: true

    /** First visible row and its offset, so the list reopens where it was left. */
    var listPosition: IntArray
        get() = saved[KEY_POSITION] ?: intArrayOf(0, 0)
        set(value) { saved[KEY_POSITION] = value }

    /**
     * New ledger contents: [purchases] as stored and [shown] as the pages show them (in the same order, each at the
     * rate of its day). [symbols] maps coin id → ticker for the coins in [purchases]; called on every rebuild, so
     * formatting follows rounding and currency changes.
     */
    fun show(purchases: List<Portfolio.Purchase>, symbols: Map<String, String>, hidden: Boolean, ready: Boolean,
             shown: List<Portfolio.Purchase> = purchases) {
        this.purchases = purchases
        this.shown = shown
        this.symbols = symbols
        this.hidden = hidden
        this.ready = ready
        publish()
    }

    fun setNewestFirst(newest: Boolean) {
        saved[KEY_ORDER] = newest
        publish()
    }

    private fun publish() {
        mutable.value = PurchasesUiState(ready, newestFirst, lines(purchases, symbols, hidden, newestFirst, shown))
    }

    companion object {
        private const val KEY_ORDER = "purchasesNewestFirst"
        private const val KEY_POSITION = "purchasesPosition"
        private const val HIDDEN = "••••"

        /**
         * Date order (newest or oldest first), ties by id: the order the table always had. The amounts are those of
         * the purchase as the pages show it ([shown], in the order of [purchases]).
         */
        @JvmStatic fun lines(purchases: List<Portfolio.Purchase>, symbols: Map<String, String>, hidden: Boolean,
                             newestFirst: Boolean, shown: List<Portfolio.Purchase> = purchases): List<PurchaseLine> {
            val order = Comparator<Portfolio.Purchase> { a, b ->
                val byDate = a.date.compareTo(b.date)
                val directed = if (newestFirst) -byDate else byDate
                if (directed != 0) directed else a.id.compareTo(b.id)
            }
            fun money(v: Double) = if (hidden) HIDDEN else Formats.money(v)
            fun paid(v: Double, code: String) = if (hidden) HIDDEN else Formats.moneyIn(v, code)
            val counted = ShownRecords(purchases, shown) { it.id }
            return purchases.sortedWith(order).map { p ->
                val deal = p.deal
                val s = counted.of(p)
                PurchaseLine(p, symbols[p.coin] ?: p.coin, Portfolio.displayDate(p.date),
                    if (deal == null) money(s.price) else paid(deal.price, deal.currency),
                    if (hidden) HIDDEN else Formats.quantity(p.quantity),
                    if (deal == null) money(s.invested) else paid(deal.amount, deal.currency))
            }
        }
    }
}
