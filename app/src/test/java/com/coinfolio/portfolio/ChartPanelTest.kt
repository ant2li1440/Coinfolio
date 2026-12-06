package com.coinfolio.portfolio

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The history frame on screen: titles, dates in UTC, and what the full and compact charts show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChartPanelTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val panel = ChartPanel(activity, kit, motion, object : ChartPanel.Host {
        override fun amountsHidden() = false
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun symbol(coin: String) = "BTC"
        override fun render() {}
        override fun show(dialog: android.app.Dialog) {}
    })

    @Before fun russian() = I18n.use(false)

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    private fun frame(): PerformanceSeries.Frame {
        val now = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 12 * 3_600_000L
        val daily = HashMap<String, Double>()
        var d = LocalDate.parse("2025-01-01")
        while (d.isBefore(LocalDate.parse("2025-03-01"))) { daily[d.toString()] = 100.0; d = d.plusDays(1) }
        val buys = listOf(Portfolio.Purchase("p1", "bitcoin", 1.0, 90.0, "2025-01-10", 90.0))
        return PerformanceSeries.build(buys, emptyList(), mapOf("bitcoin" to daily), emptyMap(),
            mapOf("bitcoin" to 100.0), now - 60_000, now, null).frame("1m")
    }

    @Test fun titlesAndExplanationsForEveryChart() {
        assertEquals(listOf("Стоимость", "Прибыль", "Доходность", "Периоды", "Цена"),
            listOf(PerformanceChartView.Type.VALUE, PerformanceChartView.Type.PROFIT, PerformanceChartView.Type.RETURN,
                PerformanceChartView.Type.BARS, PerformanceChartView.Type.PRICE).map { ChartPanel.title(it) })
        assertEquals("Прибыль = стоимость − вложено. Докупки не дают скачков.",
            ChartPanel.explanation(PerformanceChartView.Type.PROFIT))
    }

    @Test fun barsAreTitledByTheirPeriod() {
        fun bar(start: String, unit: String) = PerformanceSeries.Bar(LocalDate.parse(start), 0, 1.0, unit)
        assertEquals("Прибыль за 02-03-2025", ChartPanel.barTitle(bar("2025-03-02", "day")))
        assertEquals("Прибыль за неделю с 03-03-2025", ChartPanel.barTitle(bar("2025-03-03", "week")))
        assertEquals("Прибыль за 2 кв. 2025", ChartPanel.barTitle(bar("2025-04-01", "quarter")))
        assertEquals("Прибыль за март 2025", ChartPanel.barTitle(bar("2025-03-01", "month")))
    }

    @Test fun timesAreShownInUtc() {
        val at = LocalDate.parse("2025-03-01").toEpochDay() * 86_400_000L + 23 * 3_600_000L + 30 * 60_000L
        assertEquals("01.03.2025 23:30 UTC", ChartPanel.historyTime(at))
        assertEquals("01.03.2025", ChartPanel.axisTime(at, false))
        assertEquals("01.03 23:30", ChartPanel.axisTime(at, true))
    }

    @Test fun theFullChartHasItsHeadingsAndExplanationTheCompactOneOnlyTheChart() {
        val full = LinearLayout(activity)
        panel.render(full, frame(), null, "portfolio/1m", PerformanceChartView.Type.VALUE, false)
        assertTrue((0 until full.childCount).any { full.getChildAt(it) is PerformanceChartView })
        assertTrue(texts(full).contains(ChartPanel.explanation(PerformanceChartView.Type.VALUE)))
        val compact = LinearLayout(activity)
        panel.render(compact, frame(), null, "portfolio/1m", PerformanceChartView.Type.VALUE, true)
        assertEquals(1, compact.childCount)
        assertTrue(compact.getChildAt(0) is PerformanceChartView)
        assertFalse(texts(compact).contains(ChartPanel.explanation(PerformanceChartView.Type.VALUE)))
    }
}
