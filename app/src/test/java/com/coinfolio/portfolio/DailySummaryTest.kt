package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The headline says its texts from the app's resources, so it is read with an application: in Russian, the app's own
 * language, unless a test says otherwise (a test application starts in the language of Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DailySummaryTest {
    @Before fun russian() = I18n.use(false)

    @Test fun valueProfitAndMoveOfHeldCoins() {
        val coins = listOf(
            DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
            DailySummary.Coin("ethereum", "ETH", 2.0, 5000.0, 300.0, 3000.0),
            // Sold out: only its realised profit remains.
            DailySummary.Coin("solana", "SOL", 0.0, 0.0, 120.0, 150.0),
        )
        val s = DailySummary.evaluate(coins, mapOf("bitcoin" to 20.0, "ethereum" to -4.0))
        assertEquals(36000.0, s.value!!, 1e-9)
        assertEquals(36000.0 - 30000.0 + 420.0, s.profit!!, 1e-9)
        // BTC was 50 000 a day ago: +5 000 on 0.5 BTC; ETH was 3125: −250 on 2 ETH.
        assertEquals(5000.0 - 250.0, s.today!!.change, 1e-6)
        assertEquals(listOf("BTC", "ETH"), s.today!!.movers.map { it.symbol })
    }

    @Test fun missingPriceMeansNoValue() {
        val s = DailySummary.evaluate(listOf(DailySummary.Coin("x", "X", 1.0, 10.0, 0.0, null)), emptyMap())
        assertNull(s.value)
        assertNull(s.today)
    }

    @Test fun hiddenHeadlineHasNoAmounts() {
        val t = Insights.today(listOf(Insights.Coin("bitcoin", "BTC", 1100.0, 900.0, 200.0, 100.0, 10.0)))!!
        val app = RuntimeEnvironment.getApplication()
        assertEquals("Портфель +10,00% за сутки · больше всего BTC +10,00%", DailySummary.headline(app, t, true))
    }
}
