package com.coinfolio.portfolio.ui.asset

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.domain.Portfolio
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

/** One labelled number of the coin's statement. */
data class Figure(val label: String, val value: String, val tone: Tone = Tone.TEXT)

/** One line of the coin's ledger; exactly one of [purchase] and [operation] is set. */
data class LedgerLine(
    val key: String,
    val title: String,
    val date: String,
    val amount: String,
    val detail: String,
    val tone: Tone,
    val purchase: Portfolio.Purchase? = null,
    val operation: Portfolio.BalanceOperation? = null,
) {
    /** Read by TalkBack for the whole line. */
    val description: String get() = "$title $date. $amount. Изменить или удалить"
}

data class AssetUiState(
    val coin: String?,
    val tab: AssetTab,
    /** Pairs of figures, one row each; empty while the coin has no purchases. */
    val statement: List<Pair<Figure, Figure>>,
    /** Shown under the statement when the balance went negative. */
    val warning: String?,
    /** Overview: why there is no statement; operations: why the ledger is empty. */
    val note: String?,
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
        val symbols: Symbols, val hidden: Boolean, val ready: Boolean,
    )

    /**
     * New figures for [coin]: its [holding] (null while loading or without purchases), current
     * [quote] and position [value] (null when unknown), and the whole ledger. Called on every
     * rebuild, so formatting follows rounding, currency and the privacy switch.
     */
    @Suppress("LongParameterList")
    fun show(coin: String, holding: Portfolio.Holding?, quote: Double?, value: Double?,
             purchases: List<Portfolio.Purchase>, operations: List<Portfolio.BalanceOperation>,
             symbols: Symbols, hidden: Boolean, ready: Boolean) {
        input = Input(coin, holding, quote, value, purchases, operations, symbols, hidden, ready)
        publish()
    }

    private fun publish() {
        val i = input ?: return
        val tab = tab
        val h = i.holding
        val f = Fmt(i.hidden)
        mutable.value = if (tab == AssetTab.OVERVIEW) {
            AssetUiState(i.coin, tab, overview(h, i.quote, i.value, f),
                if (h != null && !h.balanceValid) "Отрицательный остаток. Проверьте операции." else null,
                if (h != null) null else if (i.ready) "Актив без покупок" else "Загружаем портфель…",
                emptyList())
        } else {
            val ledger = ledger(i.coin, i.purchases, i.operations, i.symbols, i.hidden)
            AssetUiState(i.coin, tab, h?.let { totals(it, f) } ?: emptyList(), null,
                if (ledger.isEmpty()) "Операций по этой монете пока нет." else null, ledger)
        }
    }

    /** The formatting rules of the page; every amount turns into dots while balances are hidden. */
    private class Fmt(val hidden: Boolean) {
        fun money(v: Double) = if (hidden) HIDDEN else Formats.money(v)
        fun signedMoney(v: Double?) = if (hidden) HIDDEN else v?.let { Formats.signedMoney(it) } ?: "—"
        fun signedPercent(v: Double?) = if (hidden) HIDDEN else v?.let { Formats.signedPercent(it) } ?: "—"
        fun unitPrice(v: Double?) = if (hidden) HIDDEN else Formats.unitPrice(v)
        fun quantity(v: Double) = if (hidden) HIDDEN else Formats.quantity(v)
        fun signedQuantity(v: Double) = if (hidden) HIDDEN else (if (v > 0) "+" else "") + Formats.quantity(v)

        /** Gains and losses lose their colour while hidden, as everywhere in the app. */
        fun tone(v: Double?) = if (hidden || v == null) Tone.MUTED else if (v < 0) Tone.NEGATIVE else Tone.POSITIVE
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
            val result = if (sold) Figure("Реализовано продажами", f.signedMoney(h.realized), f.tone(h.realized))
                else Figure("Прибыль / убыток", f.signedMoney(profit), tone)
            // Break-even differs from the average buy price only through fees and adjustments;
            // under a 10% difference one figure (the average buy price) says it all.
            val same = !h.average.isFinite() || !h.tradeAverage.isFinite() || h.tradeAverage <= 0 ||
                Math.abs(h.average - h.tradeAverage) < h.tradeAverage * SAME_PRICE_SHARE
            val rows = mutableListOf(
                Figure("Количество", f.quantity(h.quantity)) to Figure("Текущая цена", f.unitPrice(quote)),
                Figure("Вложено", f.money(h.cost)) to Figure("Средняя цена покупки", f.unitPrice(h.tradeAverage)),
            )
            rows += if (same) {
                result to (if (sold) Figure("Прибыль / убыток", f.signedMoney(profit), tone)
                    else Figure("Доходность", f.signedPercent(change), tone))
            } else {
                Figure("Безубыточность", f.unitPrice(h.average)) to result
            }
            return rows
        }

        private fun totals(h: Portfolio.Holding, f: Fmt) = listOf(
            Figure("Куплено", f.quantity(h.purchasedQuantity)) to Figure("Продано", f.quantity(h.soldQuantity)),
            Figure("Комиссии", f.quantity(h.feeQuantity)) to
                Figure("Корректировки", f.signedQuantity(h.adjustmentQuantity)),
        )

        /** Every purchase and operation of [coin], newest first (the sort is stable: purchases first on a tie). */
        @JvmStatic fun ledger(coin: String, purchases: List<Portfolio.Purchase>,
                              operations: List<Portfolio.BalanceOperation>, symbols: Symbols,
                              hidden: Boolean): List<LedgerLine> {
            val f = Fmt(hidden)
            val lines = mutableListOf<Pair<String, LedgerLine>>()
            for (p in purchases) if (p.coin == coin) {
                val swap = p.id.startsWith("swap_")
                val detail = if (swap) {
                    val from = operations.firstOrNull { it.id == p.id }?.let { symbols.of(it.coin) }
                    (if (from == null) "" else I18n.t("из ", "from ") + from + " · ") +
                        I18n.t("сделка ", "trade ") + f.money(p.invested)
                } else {
                    I18n.t("по ", "at ") + f.unitPrice(p.price) + I18n.t(" · вложено ", " · invested ") +
                        f.money(p.invested)
                }
                lines += p.date to LedgerLine("p:" + p.id, if (swap) "Обмен" else "Покупка",
                    Portfolio.displayDate(p.date), "+" + f.quantity(p.quantity), detail, Tone.TEXT, purchase = p)
            }
            for (o in operations) if (o.coin == coin) {
                val detail = when {
                    o.id.startsWith("swap_") -> o.note + " · сделка " + f.money(o.proceeds)
                    o.isSale() -> I18n.t("по ", "at ") + f.unitPrice(o.price) +
                        I18n.t(" · получено ", " · received ") + f.money(o.proceeds)
                    o.isIncome() -> I18n.t("по ", "at ") + f.unitPrice(o.price) +
                        I18n.t(" · доход ", " · income ") + f.money(o.proceeds)
                    else -> if (o.note.isEmpty() || !hidden) o.note else HIDDEN
                }
                lines += o.date to LedgerLine("o:" + o.id, title(o), Portfolio.displayDate(o.date),
                    f.signedQuantity(o.quantity), detail, if (o.quantity < 0) Tone.MUTED else Tone.TEXT, operation = o)
            }
            return lines.sortedWith { a, b -> b.first.compareTo(a.first) }.map { it.second }
        }

        @JvmStatic fun title(o: Portfolio.BalanceOperation): String = when {
            o.id.startsWith("swap_") -> "Обмен"
            o.isSale() -> "Продажа"
            o.isIncome() -> "Начисление"
            o.type == "fee" -> "Комиссия"
            else -> "Корректировка"
        }
    }
}
