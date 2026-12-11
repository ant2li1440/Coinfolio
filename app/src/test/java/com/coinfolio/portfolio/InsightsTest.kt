package com.coinfolio.portfolio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The analysis and today's story say their texts from the app's resources, so they are read with an application, in
 * Russian, the app's own language (a test application starts in the language of Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InsightsTest {
    @Before fun russian() = AppLanguage.use(false)

    @After fun backInRussian() = AppLanguage.use(false)

    private val app get() = RuntimeEnvironment.getApplication()

    private fun coin(
        id: String, symbol: String, value: Double, invested: Double, change: Double? = null, pc: Double? = null,
    ) =
        Insights.Coin(id, symbol, value, invested, value - invested, change, pc)

    @Test fun concentratedAltcoinPortfolioIsAggressiveAndUnbalanced() {
        val coins = listOf(coin("solana", "SOL", 7000.0, 5000.0), coin("bitcoin", "BTC", 2000.0, 2500.0),
            coin("pepe", "PEPE", 1000.0, 1600.0))
        val r = Insights.analyze(app, Insights.Facts(coins, 10000.0, 9100.0, 900.0))
        assertFalse(r.balanced)
        assertEquals("агрессивный", r.level)
        assertTrue(r.score >= 60)
        val text = r.paragraphs.joinToString(" ") { it.title + " " + it.text }
        assertTrue(text, text.contains("SOL (70%)"))
        assertTrue(text, text.contains("мемкоины — 10%"))
        assertTrue(text, text.contains("Больше всего принесла SOL"))
        assertTrue(text, text.contains("больше всего потеряла PEPE"))
        // Disclaimer always closes the report; no advice to buy or sell.
        assertTrue(r.paragraphs.last().text.contains("не инвестиционная рекомендация"))
        assertFalse(text.contains("покупайте") || text.contains("продавайте"))
    }

    @Test fun diversifiedPortfolioWithStablesIsBalanced() {
        val coins = listOf(coin("bitcoin", "BTC", 3500.0, 3000.0), coin("ethereum", "ETH", 3000.0, 3000.0),
            coin("tether", "USDT", 2500.0, 2500.0), coin("solana", "SOL", 1000.0, 900.0))
        val r = Insights.analyze(app, Insights.Facts(coins, 10000.0, 9400.0, 600.0))
        assertTrue(r.balanced)
        assertEquals("консервативный", r.level)
    }

    @Test fun explainsDifferenceBetweenMoneyAndPortfolioReturn() {
        val coins = listOf(coin("bitcoin", "BTC", 12000.0, 10000.0), coin("ethereum", "ETH", 8000.0, 8000.0))
        val r = Insights.analyze(app, Insights.Facts(coins, 20000.0, 18000.0, 2000.0, portfolioReturn = 25.0))
        val result = r.paragraphs.first { it.title == "Результат" }.text
        assertTrue(result, result.contains("+11,11%"))
        assertTrue(result, result.contains("без учёта докупок — +25,00%"))
        assertTrue(result, result.contains("крупные покупки пришлись на более высокие цены"))
    }

    @Test fun largeBitcoinShareIsNotAnImbalance() {
        val coins = listOf(coin("bitcoin", "BTC", 5400.0, 4000.0), coin("ethereum", "ETH", 2500.0, 2500.0),
            coin("solana", "SOL", 2100.0, 2000.0))
        val r = Insights.analyze(app, Insights.Facts(coins, 10000.0, 8500.0, 1500.0))
        assertTrue(r.balanced)
        val sol = Insights.analyze(app, Insights.Facts(listOf(coin("solana", "SOL", 5400.0, 4000.0),
            coin("bitcoin", "BTC", 4600.0, 4500.0)), 10000.0, 8500.0, 1500.0))
        assertFalse(sol.balanced)
    }

    @Test fun noQuotesMeansNoAnalysis() {
        val unpriced = listOf(Insights.Coin("x", "X", null, 100.0, null))
        val r = Insights.analyze(app, Insights.Facts(unpriced, null, 100.0, null))
        assertEquals(0, r.score)
        assertEquals("Нет оценки", r.paragraphs.single().title)
    }

    @Test fun drawdownAndDailyReturnsFromGrowthIndex() {
        val (returns, drawdown) = Insights.returnsOf(listOf(1.0, 1.1, 0.88, 0.99, 1.2))
        assertEquals(4, returns.size)
        assertEquals(10.0, returns[0], 1e-9)
        assertEquals(-20.0, returns[1], 1e-9)
        assertEquals(20.0, drawdown!!, 1e-9)
        assertNull(Insights.returnsOf(listOf(1.0)).second)
    }

    @Test fun todaySumsMovesOfHeldCoinsAndRanksMovers() {
        val coins = listOf(coin("bitcoin", "BTC", 1100.0, 900.0, 100.0, 10.0),
            coin("ethereum", "ETH", 950.0, 1000.0, -50.0, -5.0), coin("new", "NEW", 10.0, 10.0))
        val t = Insights.today(coins)
        assertNotNull(t)
        assertEquals(50.0, t!!.change, 1e-9)
        assertEquals(100 * 50.0 / 2000.0, t.percent!!, 1e-9)
        assertEquals(listOf("BTC", "ETH"), t.movers.map { it.symbol })
        assertEquals("Портфель +$50,00 (+2,5%) · больше всего BTC +10%", Insights.todayLine(app, t))
        assertEquals("Портфель вырос: сильнее всего повлияла BTC. В другую сторону — ETH.", Insights.todayStory(app, t))
        assertNull(Insights.today(listOf(coin("x", "X", 1.0, 1.0))))
    }

    @Test fun analysisIsWrittenInEnglish() {
        AppLanguage.use(true)
        val r = Insights.analyze(app, Insights.Facts(listOf(Insights.Coin("solana", "SOL", 7000.0, 5000.0, 2000.0),
            Insights.Coin("bitcoin", "BTC", 3000.0, 3500.0, -500.0)), 10000.0, 8500.0, 1500.0))
        val text = r.paragraphs.joinToString(" ") { it.title + " " + it.text }
        assertTrue(text, text.none { it in 'а'..'я' || it in 'А'..'Я' })
        assertEquals("aggressive", r.level)
    }
}
