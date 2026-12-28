package com.coinfolio.portfolio.ui.analytics

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** One coin on the analytics screen. Amounts are USD; null means no valuation. */
data class AnalyticsCoin(
    val id: String,
    val symbol: String,
    val name: String,
    val glyph: String,
    val invested: Double,
    val value: Double?,
    val profit: Double?,
    val profitPercent: Double?,
    val share: Double?,
    val investedShare: Double?,
)

/**
 * A place a part of the portfolio's value is held at (Places): an exchange by its [name], or the portfolio's own
 * records when [name] is null. [value] is in USD, [share] its part of the whole in percent.
 */
data class AnalyticsPlace(val name: String?, val value: Double, val share: Double)

data class AnalyticsState(
    val hidden: Boolean,
    val invested: Double,
    val value: Double?,
    val profit: Double?,
    val coins: List<AnalyticsCoin>,
    val missing: List<String>,
    /** Time-weighted return since the first purchase: how the holdings did, top-ups excluded. */
    val portfolioReturn: Double? = null,
    /** Records counted at today's rate, as the rate of their day is not known (DisplayLedger). */
    val atTodaysRate: Int = 0,
    /** What each month added to the result, from the first month on; none while that result is not known. */
    val months: List<MonthProfit> = emptyList(),
    /** Where the portfolio's value is held, the largest place first; none when all of it is in one place. */
    val places: List<AnalyticsPlace> = emptyList(),
    /** Whether the percents are [hidden] with the amounts, or left («Внешний вид», «Глаз»). */
    val percentsHidden: Boolean = hidden,
) {
    /** Profit relative to the money put in: what the user's own money earned. */
    val profitPercent: Double? get() = if (profit == null || invested <= 0) null else 100 * profit / invested
}

/** A coin's name, ticker and glyph, as the activity knows them. */
fun interface Assets { fun of(coin: String): Portfolio.Asset }

/**
 * The analytics tab: the figures it shows and every choice made on it (sort, modes, open
 * sections). The choices are Compose state, so the screen follows them, and are kept in the
 * saved state, so they survive rotation and process death for the account they were made for.
 */
class AnalyticsViewModel(private val saved: SavedStateHandle) : ViewModel() {
    /** Current figures; null until the ledger is loaded. Rebuilt from the ledger, never saved. */
    var data by mutableStateOf<AnalyticsState?>(null)

    /** Which of the page's tabs is open (AnalyticsTabs): the overview at first. */
    var tab by saved("tab", AnalyticsTabs.OVERVIEW)

    /** Coin table order: 0 result, 1 return, 2 value, 3 invested. */
    var sort by saved("sort", 0)
    var sortAscending by saved("sortAscending", false)

    /** The donut shows invested money instead of current value. */
    var investedMode by saved("investedMode", false)
    var selectedSlice by saved<String?>("selectedSlice", null)
    var othersOpen by saved("othersOpen", false)

    /** Best and worst coin by money instead of by percent. */
    var extremesInMoney by saved("extremesInMoney", false)
    var returnsExplained by saved("returnsExplained", false)
    var contributionOpen by saved("contributionOpen", false)
    var contributionPercent by saved("contributionPercent", false)

    /** How many months the bars of «Прибыль по месяцам» show, and how many months before the latest they end. */
    var monthsShown by saved("monthsShown", MonthsWindow.LAST_YEAR.count)
    var monthsBack by saved("monthsBack", MonthsWindow.LAST_YEAR.back)

    /**
     * An account comes in: its figures are counted anew. The choices go back to the defaults, unless they are
     * [kept]: the account is the one they were made for, its screen made again (the phone turned, the app closed
     * by the system and opened again).
     */
    fun reset(kept: Boolean) {
        data = null
        if (!kept) forgetChoices()
    }

    private fun forgetChoices() {
        tab = AnalyticsTabs.OVERVIEW
        sort = 0
        sortAscending = false
        investedMode = false
        selectedSlice = null
        othersOpen = false
        extremesInMoney = false
        returnsExplained = false
        contributionOpen = false
        contributionPercent = false
        monthsShown = MonthsWindow.LAST_YEAR.count
        monthsBack = MonthsWindow.LAST_YEAR.back
    }

    private fun <T> saved(key: String, initial: T) = object : ReadWriteProperty<Any?, T> {
        private val state = mutableStateOf(saved.get<T>(PREFIX + key) ?: initial)
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state.value = value
            saved[PREFIX + key] = value
        }
    }

    companion object {
        private const val PREFIX = "analytics."
        private const val COMPACT_CONTRIBUTION = 6

        /**
         * The screen's figures from the calculated snapshot; [portfolioReturn] comes from the all-time chart,
         * [atTodaysRate] records of the snapshot are counted at today's rate, [months] is what each month added
         * to the result, and [places] where the portfolio's value is held.
         */
        @JvmStatic
        @Suppress("LongParameterList") // the snapshot, and what the page adds to it
        fun state(
            data: PortfolioAnalytics.Snapshot,
            assets: Assets,
            hidden: Boolean,
            portfolioReturn: Double?,
            atTodaysRate: Int = 0,
            months: List<MonthProfit> = emptyList(),
            places: List<AnalyticsPlace> = emptyList(),
            percentsHidden: Boolean = hidden,
        ): AnalyticsState {
            val coins = data.rows.map { row ->
                val a = assets.of(row.coin)
                AnalyticsCoin(row.coin, a.symbol, a.name, a.glyph, row.invested ?: 0.0, row.value, row.profit,
                    row.profitPercent, row.sharePercent, row.investedSharePercent)
            }
            return AnalyticsState(hidden, data.invested, if (data.complete) data.totalValue else null,
                if (data.complete) data.totalProfit else null, coins, data.missingQuotes.map { assets.of(it).symbol },
                portfolioReturn, atTodaysRate, if (known(data)) months else emptyList(),
                if (data.complete) places else emptyList(), percentsHidden)
        }

        /** The portfolio's result is known: every coin held has a price. */
        private fun known(data: PortfolioAnalytics.Snapshot) = data.complete && data.totalProfit != null

        /** Best and worst coin by percent or by money; null with fewer than two coins to compare. */
        @JvmStatic fun extremes(coins: List<AnalyticsCoin>, inMoney: Boolean): Pair<AnalyticsCoin, AnalyticsCoin>? {
            val ranked = coins.filter { it.profitPercent != null && it.invested > 0 }
            if (ranked.size < 2) return null
            val key: (AnalyticsCoin) -> Double = if (inMoney) { c -> c.profit!! } else { c -> c.profitPercent!! }
            return ranked.maxBy(key) to ranked.minBy(key)
        }

        /** Coins with a result, worst first, by money or by percent. */
        @JvmStatic fun byContribution(coins: List<AnalyticsCoin>, percent: Boolean): List<AnalyticsCoin> {
            val amount: (AnalyticsCoin) -> Double? = if (percent) { c -> c.profitPercent } else { c -> c.profit }
            return coins.filter { amount(it) != null }.sortedBy { amount(it) }
        }

        /** The three biggest losers and winners, or every coin once opened (or when there are few). */
        @JvmStatic fun shownContribution(valued: List<AnalyticsCoin>, open: Boolean): List<AnalyticsCoin> =
            if (open || valued.size <= COMPACT_CONTRIBUTION) valued else valued.take(3) + valued.takeLast(3)

        /** Coin table rows in the chosen order; coins without that figure always go last. */
        @JvmStatic fun sorted(coins: List<AnalyticsCoin>, order: Int, ascending: Boolean): List<AnalyticsCoin> {
            val key: (AnalyticsCoin) -> Double? = when (order) {
                0 -> { c -> c.profit }
                1 -> { c -> c.profitPercent }
                2 -> { c -> c.value }
                else -> { c -> c.invested }
            }
            val known = coins.filter { key(it) != null }.sortedBy { key(it)!! }
            return (if (ascending) known else known.reversed()) + coins.filter { key(it) == null }
        }
    }
}
