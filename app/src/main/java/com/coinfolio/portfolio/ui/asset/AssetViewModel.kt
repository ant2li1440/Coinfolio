package com.coinfolio.portfolio.ui.asset

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.ShownRecords
import com.coinfolio.portfolio.ui.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The two tabs of a coin's page. [key] is what the saved state keeps. */
enum class AssetTab(val key: String) {
    OVERVIEW("overview"), OPERATIONS("operations");

    companion object {
        @JvmStatic fun of(key: String?): AssetTab = entries.firstOrNull { it.key == key } ?: OVERVIEW
    }
}

/** Colour role of a figure; the screen maps it to the palette. */
enum class Tone { TEXT, MUTED, POSITIVE, NEGATIVE }

/** One number of the coin's statement, under the app's text [label]. */
data class Figure(@StringRes val label: Int, val value: String, val tone: Tone = Tone.TEXT)

/**
 * One line of the coin's ledger, its kind the app's text [title]. A record of the user's is one of [purchase] and
 * [operation], to change or delete. One worked out of an exchange's history is neither: it says its exchange, and
 * that it is the app's estimate, or one the user has corrected, when it is ([mark]). Such an estimate is to correct
 * ([estimate], the record's id); nothing is done with a trade the exchange told.
 */
data class LedgerLine(
    val key: String,
    @StringRes val title: Int,
    val date: String,
    val amount: String,
    val detail: UiText,
    val tone: Tone,
    val purchase: Portfolio.Purchase? = null,
    val operation: Portfolio.BalanceOperation? = null,
    val mark: UiText? = null,
    val estimate: String? = null,
) {
    /** Whether the line is a record of the user's own. */
    val own: Boolean get() = purchase != null || operation != null

    /** Whether a tap opens the line: a record of the user's, or an estimate to correct. */
    val opens: Boolean get() = own || estimate != null

    /** Read by TalkBack for the whole line, in the language [context]'s app shows. */
    fun description(context: Context): String = when {
        mark == null -> Texts.get(context, R.string.ledger_line_said, Texts.get(context, title), date, amount)
        else -> Texts.get(context,
            if (estimate == null) R.string.ledger_line_held_said else R.string.ledger_line_estimate_said,
            Texts.get(context, title), date, amount, mark.said(context))
    }
}

data class AssetUiState(
    val coin: String?,
    val tab: AssetTab,
    /** Pairs of figures, one row each; empty while the coin has no purchases. */
    val statement: List<Pair<Figure, Figure>>,
    /** Shown under the statement when the balance went negative: the app's text. */
    @StringRes val warning: Int?,
    /** Overview: why there is no statement; operations: why the ledger is empty. The app's text. */
    @StringRes val note: Int?,
    val ledger: List<LedgerLine>,
)

/** Ticker of a coin id, as the activity knows it. */
fun interface Symbols { fun of(coin: String): String }

/** A coin's page: which tab is open (kept across process death) and the figures it shows. */
class AssetViewModel(private val saved: SavedStateHandle) : ViewModel() {
    private val mutable = MutableStateFlow(AssetUiState(null, tab, emptyList(), null, null, emptyList()))
    val state: StateFlow<AssetUiState> = mutable.asStateFlow()
    private var input: Input? = null

    var tab: AssetTab
        get() = AssetTab.of(saved[KEY_TAB])
        set(value) {
            saved[KEY_TAB] = value.key
            publish()
        }

    private data class Input(
        val coin: String, val holding: Portfolio.Holding?, val quote: Double?, val value: Double?,
        val purchases: List<Portfolio.Purchase>, val operations: List<Portfolio.BalanceOperation>,
        val symbols: Symbols, val hidden: Boolean, val percentsHidden: Boolean, val ready: Boolean,
        val shownPurchases: List<Portfolio.Purchase>, val shownOperations: List<Portfolio.BalanceOperation>,
        val held: HeldRecords,
    )

    /**
     * New figures for [coin]: its [holding] (null while loading or without purchases), current
     * [quote] and position [value] (null when unknown), and the whole ledger: as stored, and as the pages show it
     * ([shownPurchases] and [shownOperations], in the same order, each at the rate of its day), for the amounts of its
     * lines. The records among them that are worked out of the exchanges' histories are [held]'s. Called on every
     * rebuild, so formatting follows rounding, currency and the privacy switch.
     */
    @Suppress("LongParameterList") // the page's figures, its ledger twice, and how to say them
    fun show(coin: String, holding: Portfolio.Holding?, quote: Double?, value: Double?,
             purchases: List<Portfolio.Purchase>, operations: List<Portfolio.BalanceOperation>,
             symbols: Symbols, hidden: Boolean, ready: Boolean,
             shownPurchases: List<Portfolio.Purchase> = purchases,
             shownOperations: List<Portfolio.BalanceOperation> = operations,
             held: HeldRecords = HeldRecords.NONE, percentsHidden: Boolean = hidden) {
        input = Input(coin, holding, quote, value, purchases, operations, symbols, hidden, percentsHidden, ready,
            shownPurchases, shownOperations, held)
        publish()
    }

    private fun publish() {
        val i = input ?: return
        val tab = tab
        val h = i.holding
        val f = Fmt(i.hidden, i.percentsHidden)
        mutable.value = if (tab == AssetTab.OVERVIEW) {
            AssetUiState(i.coin, tab, overview(h, i.quote, i.value, f),
                if (h != null && !h.balanceValid) R.string.negative_balance else null,
                if (h != null) null else if (i.ready) R.string.asset_without_purchases else R.string.loading_portfolio,
                emptyList())
        } else {
            val ledger = ledger(i.coin, i.purchases, i.operations, i.symbols, i.hidden,
                i.shownPurchases, i.shownOperations, i.held)
            AssetUiState(i.coin, tab, h?.let { totals(it, f) } ?: emptyList(), null, ledgerNote(ledger, i), ledger)
        }
    }

    /**
     * Over the ledger: that it is empty, or what its lines from the exchanges are, and what can be done with the
     * estimates among them, the app's before those the user has corrected.
     */
    @StringRes
    private fun ledgerNote(ledger: List<LedgerLine>, i: Input): Int? = when {
        ledger.isEmpty() -> R.string.no_coin_operations
        ledger.all { it.own } -> null
        i.held.estimates(i.coin) -> R.string.ledger_estimate_note
        ledger.any { it.estimate != null } -> R.string.ledger_corrected_note
        else -> R.string.ledger_held_note
    }

    /** The formatting rules of the page; every amount turns into dots while balances are hidden. */
    private class Fmt(val hidden: Boolean, val percentsHidden: Boolean = hidden) {
        fun money(v: Double) = if (hidden) HIDDEN else Formats.money(v)
        fun moneyIn(v: Double, code: String) = if (hidden) HIDDEN else Formats.moneyIn(v, code)
        fun unitPriceIn(v: Double, code: String) = if (hidden) HIDDEN else Formats.unitPriceIn(v, code)
        fun signedMoney(v: Double?) = if (hidden) HIDDEN else v?.let { Formats.signedMoney(it) } ?: "—"
        fun signedPercent(v: Double?) = if (percentsHidden) HIDDEN else v?.let { Formats.signedPercent(it) } ?: "—"
        fun unitPrice(v: Double?) = if (hidden) HIDDEN else Formats.unitPrice(v)
        fun quantity(v: Double) = if (hidden) HIDDEN else Formats.quantity(v)
        fun signedQuantity(v: Double) = if (hidden) HIDDEN else (if (v > 0) "+" else "") + Formats.quantity(v)

        /** Gains and losses lose their colour while the percents are hidden, as everywhere in the app. */
        fun tone(v: Double?) =
            if (percentsHidden || v == null) Tone.MUTED else if (v < 0) Tone.NEGATIVE else Tone.POSITIVE
    }

    companion object {
        private const val KEY_TAB = "assetTab"
        private const val HIDDEN = "••••"
        private const val SAME_PRICE_SHARE = 0.10

        private fun overview(
            h: Portfolio.Holding?, quote: Double?, value: Double?, f: Fmt,
        ): List<Pair<Figure, Figure>> {
            if (h == null) return emptyList()
            val profit = h.totalProfit(value)
            val change = if (profit == null || !(h.grossCost > 0)) null else profit / h.grossCost * 100
            val tone = f.tone(profit)
            val sold = h.realized != 0.0
            val result = if (sold) Figure(R.string.realized_by_sales, f.signedMoney(h.realized), f.tone(h.realized))
                else Figure(R.string.profit_loss, f.signedMoney(profit), tone)
            // Break-even differs from the average buy price only through fees and adjustments;
            // under a 10% difference one figure (the average buy price) says it all.
            val same = !h.average.isFinite() || !h.tradeAverage.isFinite() || h.tradeAverage <= 0 ||
                Math.abs(h.average - h.tradeAverage) < h.tradeAverage * SAME_PRICE_SHARE
            val rows = mutableListOf(
                Figure(R.string.quantity, f.quantity(h.quantity)) to Figure(R.string.current_price, f.unitPrice(quote)),
                Figure(R.string.put_in, f.money(h.cost)) to
                    Figure(R.string.average_buy_price, f.unitPrice(h.tradeAverage)),
            )
            rows += if (same) {
                result to (if (sold) Figure(R.string.profit_loss, f.signedMoney(profit), tone)
                    else Figure(R.string.return_figure, f.signedPercent(change), tone))
            } else {
                Figure(R.string.break_even, f.unitPrice(h.average)) to result
            }
            return rows
        }

        private fun totals(h: Portfolio.Holding, f: Fmt) = listOf(
            Figure(R.string.bought, f.quantity(h.purchasedQuantity)) to
                Figure(R.string.sold, f.quantity(h.soldQuantity)),
            Figure(R.string.fees, f.quantity(h.feeQuantity)) to
                Figure(R.string.adjustments, f.signedQuantity(h.adjustmentQuantity)),
        )

        /**
         * Every purchase and operation of [coin], newest first (the sort is stable: purchases first on a tie). Each
         * line says the amounts of its record as the pages show it ([shownPurchases] and [shownOperations], in the
         * order of [purchases] and [operations]: at the rate of its day) and keeps the stored record for editing.
         * A record that is [held]'s, worked out of an exchange's history, is not to edit: its line says the exchange.
         */
        @Suppress("LongParameterList") // the ledger twice, and how to say it
        @JvmStatic
        fun ledger(coin: String, purchases: List<Portfolio.Purchase>,
                   operations: List<Portfolio.BalanceOperation>, symbols: Symbols,
                   hidden: Boolean, shownPurchases: List<Portfolio.Purchase> = purchases,
                   shownOperations: List<Portfolio.BalanceOperation> = operations,
                   held: HeldRecords = HeldRecords.NONE): List<LedgerLine> {
            val f = Fmt(hidden)
            val bought = ShownRecords(purchases, shownPurchases) { it.id }
            val moved = ShownRecords(operations, shownOperations) { it.id }
            val lines = mutableListOf<Pair<String, LedgerLine>>()
            for (p in purchases) if (p.coin == coin) {
                val title = if (p.id.startsWith("swap_")) R.string.swap else R.string.purchase
                lines += p.date to LedgerLine("p:" + p.id, title, Portfolio.displayDate(p.date),
                    "+" + f.quantity(p.quantity), purchaseDetail(p, bought.of(p), operations, symbols, f), Tone.TEXT,
                    purchase = p.takeIf { held.source(it.id) == null }, mark = mark(held, p.id),
                    estimate = estimate(held, p.id))
            }
            for (o in operations) if (o.coin == coin) {
                lines += o.date to LedgerLine("o:" + o.id, title(o), Portfolio.displayDate(o.date),
                    f.signedQuantity(o.quantity), operationDetail(o, moved.of(o), f),
                    if (o.quantity < 0) Tone.MUTED else Tone.TEXT,
                    operation = o.takeIf { held.source(it.id) == null }, mark = mark(held, o.id),
                    estimate = estimate(held, o.id))
            }
            return lines.sortedWith { a, b -> b.first.compareTo(a.first) }.map { it.second }
        }

        /**
         * The exchange the record [id] is worked out of, and that it is an estimate, or one the user has corrected;
         * null for the user's own.
         */
        private fun mark(held: HeldRecords, id: String): UiText? {
            val exchange = held.source(id)?.let { UiText.Made(Exchanges.title(it)) } ?: return null
            return when {
                held.estimate(id) -> UiText.Resource(R.string.ledger_estimate_mark, listOf(exchange))
                held.was(id) != null -> UiText.Resource(R.string.ledger_corrected_mark, listOf(exchange))
                else -> exchange
            }
        }

        /** [id] where its record is an estimate of an exchange's, the app's or as the user corrected it. */
        private fun estimate(held: HeldRecords, id: String): String? =
            id.takeIf { held.estimate(it) || held.was(it) != null }

        /** What [p] cost, with the amounts of [shown], its record as the pages show it; a swap names the coin given. */
        private fun purchaseDetail(p: Portfolio.Purchase, shown: Portfolio.Purchase,
                                   operations: List<Portfolio.BalanceOperation>, symbols: Symbols, f: Fmt): UiText {
            if (p.id.startsWith("swap_")) {
                val from = operations.firstOrNull { it.id == p.id }?.let { symbols.of(it.coin) }
                return if (from == null) UiText.Resource(R.string.trade_amount, listOf(f.money(shown.invested)))
                else UiText.Resource(R.string.from_coin_trade, listOf(from, f.money(shown.invested)))
            }
            // A purchase paid in another currency is said in it, as typed.
            val deal = p.deal
            return UiText.Resource(R.string.at_price_invested,
                if (deal == null) listOf(f.unitPrice(shown.price), f.money(shown.invested))
                else listOf(f.unitPriceIn(deal.price, deal.currency), f.moneyIn(deal.amount, deal.currency)))
        }

        /** What [o] moved, with the amounts of [shown], its record as the pages show it. */
        private fun operationDetail(o: Portfolio.BalanceOperation, shown: Portfolio.BalanceOperation, f: Fmt): UiText =
            when {
                // The note was written in Russian when the swap was made, and is kept so: said as written.
                o.id.startsWith("swap_") ->
                    UiText.Resource(R.string.note_trade, listOf(UiText.Made(o.note), f.money(shown.proceeds)))
                o.isSale() -> UiText.Resource(R.string.at_price_received,
                    listOf(f.unitPrice(shown.price), f.money(shown.proceeds)))
                o.isIncome() -> UiText.Resource(R.string.at_price_income,
                    listOf(f.unitPrice(shown.price), f.money(shown.proceeds)))
                else -> UiText.Made(if (o.note.isEmpty() || !f.hidden) o.note else HIDDEN)
            }

        /** The app's text that names [o]'s kind. */
        @StringRes
        @JvmStatic
        fun title(o: Portfolio.BalanceOperation): Int = when {
            o.id.startsWith("swap_") -> R.string.swap
            o.isSale() -> R.string.sale
            o.isIncome() -> R.string.income
            o.type == "fee" -> R.string.fee
            else -> R.string.adjustment
        }
    }
}
