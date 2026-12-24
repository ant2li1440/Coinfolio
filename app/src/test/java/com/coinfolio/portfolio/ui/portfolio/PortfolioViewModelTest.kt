package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.AppContainer
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The home list: search, sort and which coins it shows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PortfolioViewModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val settings = AppContainer.of(context).settings
    private val names = AssetNames { id ->
        when (id) {
            "bitcoin" -> Portfolio.Asset("bitcoin", "BTC", "Bitcoin", "₿")
            "ethereum" -> Portfolio.Asset("ethereum", "ETH", "Ethereum", "Ξ")
            else -> Portfolio.Asset(id, "SOL", "Solana", "◎")
        }
    }

    private fun buy(id: String, coin: String, quantity: Double, invested: Double) =
        Portfolio.Purchase(id, coin, quantity, invested / quantity, "2026-01-10", invested)

    /** BTC worth $30 000, ETH worth $6 000, and SOL sold in full. */
    private fun snapshot(): PortfolioAnalytics.Snapshot {
        val buys = listOf(buy("b", "bitcoin", .5, 20000.0), buy("e", "ethereum", 2.0, 8000.0),
            buy("s", "solana", 10.0, 1000.0))
        val sold = listOf(Portfolio.BalanceOperation.sale("x", "solana", 10.0, 150.0, 1500.0, "2026-02-01", ""))
        val quotes = mapOf("bitcoin" to 60000.0, "ethereum" to 3000.0, "solana" to 150.0)
        val ranks = mapOf("bitcoin" to 1, "ethereum" to 2, "solana" to 5)
        return PortfolioAnalytics.calculate(Portfolio.holdings(buys, sold), quotes, ranks)
    }

    @Before fun russian() = AppLanguage.use(false)

    private fun model(saved: SavedStateHandle = SavedStateHandle()) = PortfolioViewModel(saved, settings)

    @Test fun soldCoinsLeaveTheListAndSearchMatchesNameOrTicker() {
        val m = model()
        assertEquals(listOf("bitcoin", "ethereum"), m.rows(snapshot(), names).map { it.coin })
        m.query = "  eth "
        assertEquals(listOf("ethereum"), m.rows(snapshot(), names).map { it.coin })
        m.query = "BITC"
        assertEquals(listOf("bitcoin"), m.rows(snapshot(), names).map { it.coin })
        m.query = "sol"
        assertEquals(emptyList<String>(), m.rows(snapshot(), names).map { it.coin })
        assertEquals("Активы не найдены", Texts.get(context, PortfolioViewModel.emptyMessage(m.query)))
        assertEquals("Начните с первой покупки", Texts.get(context, PortfolioViewModel.emptyMessage(" ")))
    }

    @Test fun sortIsSavedInTheDeviceFileUnderItsOldKey() {
        val m = model()
        assertEquals(PortfolioAnalytics.SORT_SHARE, m.sort)
        m.sort = PortfolioAnalytics.SORT_RANK
        val file = context.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE)
        assertEquals(PortfolioAnalytics.SORT_RANK, file.getString("portfolioSort", null))
        assertEquals(PortfolioAnalytics.SORT_RANK, model().sort)
        // An unknown saved value falls back to the share order, as before.
        file.edit().putString("portfolioSort", "garbage").commit()
        assertEquals(PortfolioAnalytics.SORT_SHARE, model().sort)
    }

    @Test fun searchSurvivesProcessDeathAndTogglesLikeTheIcon() {
        val saved = SavedStateHandle()
        val m = model(saved)
        m.toggleSearch()
        assertTrue(m.searchVisible)
        m.query = "btc"
        val again = model(saved)
        assertEquals("btc", again.query)
        assertTrue(again.searchShown)
        // With text typed, the icon closes the field and clears it.
        again.toggleSearch()
        assertFalse(again.searchVisible)
        assertEquals("", again.query)
        again.searchVisible = true
        again.query = "x"
        again.reset()
        assertFalse(again.searchShown)
    }

    /** Which list the home page shows survives process death, and another account starts over the coins. */
    @Test fun theListShownSurvivesProcessDeathAndStartsOverWithAnAccount() {
        val saved = SavedStateHandle()
        val m = model(saved)
        assertFalse("The coins at first", m.exchangesShown)
        m.exchangesShown = true
        val again = model(saved)
        assertTrue(again.exchangesShown)
        again.reset()
        assertFalse(again.exchangesShown)
        assertFalse("Kept so", model(saved).exchangesShown)
    }
}
