package com.coinfolio.portfolio

import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The headline and the widget say their texts from the app's resources, so they are read with an application: in
 * Russian, the app's own language, unless a test says otherwise (a test application starts in the language of
 * Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DailySummaryTest {
    @Before fun russian() = AppLanguage.use(false)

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

    /**
     * A coin sold out whose price is not known (taken off the market, or unknown to the fallback sources) is worth
     * nothing and still brings what its sales realised, as on the home page.
     */
    @Test fun aSoldOutCoinWithoutAPriceKeepsWhatItsSalesRealised() {
        val coins = listOf(
            DailySummary.Coin("bitcoin", "BTC", 0.5, 25000.0, 0.0, 60000.0),
            DailySummary.Coin("dogecoin", "DOGE", 0.0, 0.0, 420.0, null),
        )
        val s = DailySummary.evaluate(coins, mapOf("bitcoin" to 20.0))
        assertEquals(30000.0, s.value!!, 1e-9)
        assertEquals(30000.0 - 25000.0 + 420.0, s.profit!!, 1e-9)
        assertEquals(listOf("BTC"), s.today!!.movers.map { it.symbol })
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

    /** Without a saved summary (no account has opened the app) the widget asks to sign in, in the app's language. */
    @Test fun theWidgetAsksToSignInInTheAppsLanguage() {
        val app = RuntimeEnvironment.getApplication()
        fun said(views: View, id: Int) = views.findViewById<TextView>(id).text.toString()
        val languages = listOf(
            Triple(false, "ПОРТФЕЛЬ", "Откройте Coinfolio и войдите"),
            Triple(true, "PORTFOLIO", "Open Coinfolio and sign in"),
        )
        try {
            for ((english, label, change) in languages) {
                AppLanguage.use(english)
                val views = DailySummary.widgetViews(app).apply(app, FrameLayout(app))
                assertEquals(label, said(views, R.id.widget_label))
                assertEquals("—", said(views, R.id.widget_value))
                assertEquals(change, said(views, R.id.widget_change))
            }
        } finally {
            AppLanguage.use(false)
        }
    }
}
