package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.AppContainer
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.domain.AssetList
import com.coinfolio.portfolio.domain.ExchangeBalance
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
            "tether" -> Portfolio.Asset("tether", "USDT", "Tether", "₮")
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

    /** The portfolio's own assets: no exchange holds anything. */
    private fun own() = AssetList.of(snapshot(), emptyList(), { null }, emptyMap())

    /**
     * With what the exchanges hold. Binance: 1 BTC, 3 SOL (the coin sold in full), 400 USDT and 3 of a token it does
     * not price. OKX: 5 ETH. Tether is third by market rank, ahead of solana, and worth less than the solana held.
     */
    private fun held(): AssetList {
        val balances = listOf(
            ExchangeBalance("binance", "BTC", 1.0, 60_100.0),
            ExchangeBalance("binance", "SOL", 3.0, 151.0),
            ExchangeBalance("binance", "USDT", 400.0, 1.0),
            ExchangeBalance("binance", "XYZ", 3.0, null),
            ExchangeBalance("okx", "ETH", 5.0, 3_010.0),
        )
        val coins = mapOf("BTC" to "bitcoin", "ETH" to "ethereum", "SOL" to "solana", "USDT" to "tether")
        return AssetList.of(snapshot(), balances, { coins[it] }, mapOf("tether" to 3))
    }

    @Test fun soldCoinsLeaveTheListAndSearchMatchesNameOrTicker() {
        val m = model()
        assertEquals(listOf("bitcoin", "ethereum"), m.lines(own(), names).map { it.coin })
        m.query = "  eth "
        assertEquals(listOf("ethereum"), m.lines(own(), names).map { it.coin })
        m.query = "BITC"
        assertEquals(listOf("bitcoin"), m.lines(own(), names).map { it.coin })
        m.query = "sol"
        assertEquals(emptyList<String>(), m.lines(own(), names).map { it.coin })
        assertEquals("Активы не найдены", Texts.get(context, PortfolioViewModel.emptyMessage(m.query)))
        assertEquals("Начните с первой покупки", Texts.get(context, PortfolioViewModel.emptyMessage(" ")))
    }

    /**
     * What the exchanges hold is listed with the coins, each asset once: a coin sold in full is back while an
     * exchange holds some, and an asset that is no coin the app knows goes by its ticker.
     */
    @Test fun whatTheExchangesHoldIsListedWithTheCoins() {
        val m = model()
        // By value: 90 100, 21 050, 453, 400, and the one without a price last.
        assertEquals(
            listOf("bitcoin", "ethereum", "solana", "tether", "exchange:XYZ"),
            m.lines(held(), names).map { it.key },
        )
        m.sort = PortfolioAnalytics.SORT_RANK
        assertEquals(
            "By market rank: 1, 2, 3, 5, and the one without a rank last",
            listOf("bitcoin", "ethereum", "tether", "solana", "exchange:XYZ"),
            m.lines(held(), names).map { it.key },
        )
    }

    @Test fun theSearchFindsWhatTheExchangesHoldByNameOrTicker() {
        val m = model()
        m.query = "sol"
        assertEquals("Sold in full, and held by an exchange", listOf("solana"), m.lines(held(), names).map { it.key })
        m.query = "usdt"
        assertEquals(listOf("tether"), m.lines(held(), names).map { it.key })
        m.query = "Tether"
        assertEquals(listOf("tether"), m.lines(held(), names).map { it.key })
        m.query = "xy"
        assertEquals("By the exchange's ticker", listOf("exchange:XYZ"), m.lines(held(), names).map { it.key })
        m.query = "binance"
        assertEquals("Not by the exchange", emptyList<String>(), m.lines(held(), names).map { it.key })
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
