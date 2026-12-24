package com.coinfolio.portfolio.ui.portfolio

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.domain.AssetLine
import com.coinfolio.portfolio.domain.AssetList
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.util.Locale

/** A coin's name and ticker, as the activity knows them. */
fun interface AssetNames { fun of(coin: String): Portfolio.Asset }

/**
 * The lists on the home page: which of the two is shown, the coins or the exchanges; the coins' search (both kept
 * across process death), their sort order (kept on the device) and which rows their list shows.
 */
class PortfolioViewModel(private val saved: SavedStateHandle, private val settings: SettingsRepository) : ViewModel() {
    /** Text typed into the search field. */
    var query: String
        get() = saved[KEY_QUERY] ?: ""
        set(value) { saved[KEY_QUERY] = value }

    /** The search field is open (it also stays open while [query] is not empty). */
    var searchVisible: Boolean
        get() = saved[KEY_SEARCH] ?: false
        set(value) { saved[KEY_SEARCH] = value }

    val searchShown: Boolean get() = searchVisible || query.isNotEmpty()

    /** The home page shows the connected exchanges («Биржи») in place of the coins («Активы»). */
    var exchangesShown: Boolean
        get() = saved[KEY_EXCHANGES] ?: false
        set(value) { saved[KEY_EXCHANGES] = value }

    private var cachedSort: String? = null

    /** [PortfolioAnalytics.SORT_SHARE] or [PortfolioAnalytics.SORT_RANK]. */
    var sort: String
        get() = cachedSort ?: settings.portfolioSort().also { cachedSort = it }
        set(value) {
            cachedSort = value
            settings.setPortfolioSort(value)
        }

    /** The search icon in the list heading: opens the field, or closes it and clears the text. */
    fun toggleSearch() {
        searchVisible = !searchVisible && query.isEmpty()
        if (!searchVisible) query = ""
    }

    /** Closed and empty, over the coins, as after switching accounts. The sort is a device choice and stays. */
    fun reset() {
        query = ""
        searchVisible = false
        exchangesShown = false
    }

    /**
     * Lines of [assets] in the chosen order that match the search; a coin sold in full lives elsewhere, unless an
     * exchange holds some of it.
     */
    fun lines(assets: AssetList, names: AssetNames): List<AssetLine> = lines(assets, sort, query, names)

    companion object {
        private const val KEY_QUERY = "portfolioQuery"
        private const val KEY_SEARCH = "searchVisible"
        private const val KEY_EXCHANGES = "exchangesShown"

        /**
         * The lines of [assets] in the order of [sort] that [query] matches: by the coin's name or ticker, as
         * [names] has them, or by the ticker an exchange calls it.
         */
        @JvmStatic fun lines(assets: AssetList, sort: String, query: String, names: AssetNames): List<AssetLine> {
            val needle = query.trim().lowercase(Locale.ROOT)
            return assets.sorted(sort).filter { line ->
                val coin = line.coin?.let { names.of(it) }
                val called = listOfNotNull(coin?.name, coin?.symbol, line.ticker)
                (!line.soldOut || line.held.isNotEmpty()) && called.any { it.lowercase(Locale.ROOT).contains(needle) }
            }
        }

        /** Shown instead of the rows when none are left: one of the app's texts. */
        @StringRes
        @JvmStatic
        fun emptyMessage(query: String): Int =
            if (query.trim().isEmpty()) R.string.first_purchase else R.string.no_assets_found

        @JvmStatic fun factory(settings: SettingsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
                    PortfolioViewModel(extras.createSavedStateHandle(), settings) as T
            }
    }
}
