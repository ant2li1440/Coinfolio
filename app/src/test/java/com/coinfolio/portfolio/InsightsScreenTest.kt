package com.coinfolio.portfolio

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** «Сегодня» and «Анализ портфеля» draw what Insights calculated, and hide amounts when asked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InsightsScreenTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private var hidden = false
    private val opened = mutableListOf<String>()
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val screen = InsightsScreen(activity, kit, motion, object : InsightsScreen.Host {
        override fun amountsHidden() = hidden
        override fun assetName(coin: String) = if (coin == "bitcoin") "Bitcoin" else "Ethereum"
        override fun openAsset(coin: String) { opened += coin }
    })

    @Before fun russian() = I18n.use(false)

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    private fun coin(id: String, symbol: String, change: Double, percent: Double) =
        Insights.Coin(id, symbol, 1000.0, 900.0, 100.0, change, percent)

    @Test fun beforeYesterdaysPricesThePageWaits() {
        val page = LinearLayout(activity)
        screen.renderToday(page, null, 2)
        assertEquals(listOf("Ждём вчерашние котировки. Потяните главный экран вниз, чтобы обновить цены."), texts(page))
    }

    @Test fun todayShowsTheChangeTheMoversAndTheCoinsWithoutAPrice() {
        val today = Insights.Today(-150.0, -1.5, listOf(coin("bitcoin", "BTC", -200.0, -2.0),
            coin("ethereum", "ETH", 50.0, 1.0)))
        val page = LinearLayout(activity)
        screen.renderToday(page, today, 3)
        val shown = texts(page)
        assertTrue(shown.contains(Formats.signedMoney(-150.0)))
        assertTrue(shown.contains(Formats.signedPercent(-1.5) + " к стоимости сутки назад"))
        assertTrue(shown.contains("BTC"))
        assertTrue(shown.contains("цена " + Formats.signedPercent(1.0)))
        assertTrue(shown.last().endsWith("Без вчерашней цены: 1 монета."))
        // A mover row opens its coin.
        fun rows(v: View, out: MutableList<View> = mutableListOf()): List<View> {
            if (v.contentDescription?.toString()?.endsWith("Открыть монету") == true) out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) rows(v.getChildAt(i), out)
            return out
        }
        rows(page)[1].performClick()
        assertEquals(listOf("ethereum"), opened)
    }

    @Test fun hiddenAmountsHideTheDaysMoney() {
        hidden = true
        val page = LinearLayout(activity)
        screen.renderToday(page, Insights.Today(-150.0, -1.5, listOf(coin("bitcoin", "BTC", -200.0, -2.0))), 1)
        val shown = texts(page)
        assertFalse(shown.contains(Formats.signedMoney(-150.0)))
        assertTrue(shown.contains(InsightsScreen.PRIVATE_VALUE))
    }

    @Test fun analysisShowsTheScoreAndEveryParagraph() {
        val report = Insights.Report(64, "умеренный", false, listOf(
            Insights.Paragraph("Структура", "Биткоин — 60% портфеля.", 0),
            Insights.Paragraph("", "Это не инвестиционная рекомендация.", 0)))
        val page = LinearLayout(activity)
        screen.renderAnalysis(page, report, false)
        val shown = texts(page)
        assertTrue(shown.contains("64 / 100"))
        assertTrue(shown.contains("Профиль риска: умеренный"))
        assertTrue(shown.contains("Структура"))
        assertTrue(shown.contains("Биткоин — 60% портфеля."))
        assertEquals("Это не инвестиционная рекомендация.", shown.last())
    }
}
