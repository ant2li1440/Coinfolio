package com.coinfolio.portfolio

import android.content.SharedPreferences
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.PagePart
import java.time.Duration
import java.time.LocalDate
import java.util.function.BooleanSupplier
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The value history panel without the activity: what it shows while waiting, the chart, and its switches. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryChartsTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val prefs: SharedPreferences = activity.getSharedPreferences("history-charts-test", 0)
    private var hidden = false
    private var ready = true
    private var renders = 0
    private var display = DisplayLedger.Display("USD", 1.0, LocalDate.now()) { null }
    private var dayRates = 0
    private val purchases = mutableListOf(Portfolio.Purchase("p1", "bitcoin", 0.5, 60000.0, "2025-10-01", 30000.0))
    private val chartPanel = ChartPanel(activity, kit, motion, object : ChartPanel.Host {
        override fun amountsHidden() = hidden
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun symbol(coin: String) = "BTC"
        override fun render() {}
        override fun show(dialog: android.app.Dialog) {}
    })
    private val host = object : HistoryCharts.Host {
        override fun foreground() = true
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun session() = BooleanSupplier { true }
        override fun backups(): LocalBackups? = null // no account files: nothing is downloaded
        override fun uid() = "history-test"
        override fun purchases() = purchases
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
        override fun quotes() = mapOf("bitcoin" to 68400.0)
        override fun quoteTime() = 1_770_000_000_000L
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun chart() = chartPanel
        override fun preferences() = prefs
        override fun render() { renders++ }
        override fun requestRender() { renders++ }
        override fun toast(message: String) {}
        override fun display() = display
        override fun dayRatesRevision() = dayRates
    }
    private val history = HistoryCharts(activity, kit, host)

    /** Where [held] calculates its charts: the calculation waits there until the test lets it answer. */
    private val work = StandardTestDispatcher()
    private val held = HistoryCharts(activity, kit, host, SerialWork(work))

    /** Takes the panel and the Compose in it off screen and lets them finish, so the next test draws. */
    @After fun settle() {
        held.destroy()
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    @Before fun russian() {
        AppLanguage.use(false)
        prefs.edit().clear().commit()
    }

    /** The texts [panel] shows, whether Views or Compose draw them (it is put on screen for that). */
    private fun texts(panel: View) = shownTexts(panel)

    /**
     * [panel] put on screen, so the options in it are there whether Views or Compose draw them: what a
     * screen reader finds ([UiNodes.find]) and the labels shown ([shownTexts]).
     */
    private fun shown(panel: View): View {
        activity.setContentView(panel)
        shadowOf(Looper.getMainLooper()).idle()
        return panel
    }

    private fun shownTexts(panel: View) = UiNodes.texts(shown(panel)).map { it.value }

    private fun panel() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    /** [part] (a history panel) drawn alone in a Compose view, as a page draws its parts. */
    private fun drawn(part: PagePart): View = ComposeView(activity).apply { setContent { part.Content() } }

    @Test fun aPanelWithATitleShowsItOverThePeriodsAndOneWithoutShowsNone() {
        hidden = true
        val titled = history.panel(null, "История портфеля", emptyList())
        assertEquals("История портфеля", titled.title)
        assertEquals("The title comes first", listOf("История портфеля", "24ч"), texts(drawn(titled)).take(2))
        val untitled = history.panel(null, null, emptyList())
        assertNull(untitled.title)
        assertEquals("The periods come first", "24ч", texts(drawn(untitled)).first())
    }

    @Test fun hiddenAmountsAndLoadingLedgerShowNoChart() {
        hidden = true
        val p = panel()
        p.addView(drawn(history.card(null, emptyList())))
        assertTrue(texts(p).contains("История скрыта"))
        assertTrue("Periods stay available", shownTexts(p).containsAll(PERIODS))
        assertTrue("Portfolio chart types", shownTexts(p).containsAll(listOf("Стоимость", "Прибыль")))
        assertFalse(history.inView())
        hidden = false
        ready = false
        val q = panel()
        q.addView(drawn(history.card(null, emptyList())))
        assertTrue(texts(q).contains("Загружаем портфель…"))
    }

    @Test fun chartIsCalculatedOffTheMainThreadThenDrawn() {
        history.beforeRender()
        val first = panel()
        first.addView(drawn(history.card(null, emptyList())))
        assertTrue(texts(first).contains("Подготавливаем историю…"))
        assertTrue(history.inView())
        var waited = 0
        while (renders == 0 && waited++ < 500) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals("The finished calculation asks for one redraw", 1, renders)
        val second = panel()
        second.addView(drawn(history.card(null, emptyList())))
        assertFalse(texts(second).contains("Подготавливаем историю…"))
        val shown = texts(second)
        assertTrue("Value now: 0.5 BTC × 68 400 USD", shown.contains(Formats.money(34200.0)))
        // Nothing was downloaded, so the past days are counted without the coin and say so.
        assertTrue(shown.any {
            it.startsWith("Нет котировок для BITCOIN в ")
                && it.endsWith(" дн. — эти дни посчитаны без них (и стоимость, и вложения).")
        })
        assertTrue(shown.contains("Доступные котировки загружены"))
        assertNotNull("All-time frame for the analytics", history.portfolioAllTime())
        history.beforeRender()
        history.afterRender()
        assertFalse(history.inView())
    }

    /** A page with [held]'s portfolio chart is drawn: the chart is asked for. */
    private fun drawThePortfolioChart(): LinearLayout {
        held.beforeRender()
        val panel = panel()
        panel.addView(drawn(held.card(null, emptyList())))
        held.afterRender()
        return panel
    }

    /** The calculation answers what was asked so far, and the panel hears it. */
    private fun calculate() {
        work.scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun aChartIsDrawnWhenItsCalculationAnswers() {
        assertTrue(texts(drawThePortfolioChart()).contains("Подготавливаем историю…"))
        assertEquals("Nothing to redraw before the answer", 0, renders)
        calculate()
        assertEquals("The finished calculation asks for one redraw", 1, renders)
        assertNotNull(held.portfolioAllTime())
        assertFalse(texts(drawThePortfolioChart()).contains("Подготавливаем историю…"))
    }

    /** Three months and three years are offered like the other periods: chosen, each is drawn from its own frame. */
    @Test fun threeMonthsAndThreeYearsAreChosenAndDrawn() {
        drawThePortfolioChart()
        calculate()
        for ((label, horizon) in listOf("3м" to "3m", "3г" to "3y")) {
            assertTrue(UiNodes.find(shown(drawThePortfolioChart()), "Период: $label")!!.click())
            assertEquals(horizon, held.horizon())
            val drawn = shown(drawThePortfolioChart())
            assertNotNull("$label is chosen", UiNodes.find(drawn, "Период: $label, выбрано"))
            val words = UiNodes.texts(drawn).map { it.value }
            assertFalse("$label has a frame", words.contains("Не удалось рассчитать историю"))
            assertFalse("Counted with the others", words.contains("Подготавливаем историю…"))
            val chart = UiNodes.all(drawn).lastOrNull()?.description.orEmpty()
            assertTrue("$label draws the chart: $chart", chart.startsWith("График стоимости"))
        }
        assertEquals("Counted once, with the others: only the two choices redraw", 3, renders)
    }

    /** Two fingers step the period one at a time, as far as the periods go; each step draws the page again. */
    @Test fun aStepTakesTheNextPeriodAsFarAsThePeriodsGo() {
        assertEquals(PerformanceSeries.H_ALL, history.horizon())
        assertFalse("Nothing longer than All", history.step(1))
        assertEquals("Nothing drawn again", 0, renders)
        val shorter = List(PERIODS.size - 1) {
            assertTrue(history.step(-1))
            history.horizon()
        }
        assertEquals(listOf("3y", "1y", "3m", "1m", "7d", "1d"), shorter)
        assertFalse("Nothing shorter than 24h", history.step(-1))
        assertEquals("Each step drew the page again", PERIODS.size - 1, renders)
        assertTrue(history.step(2))
        assertEquals("Two steps at once", "1m", history.horizon())
        assertTrue("As far as the periods go", history.step(PERIODS.size))
        assertEquals(PerformanceSeries.H_ALL, history.horizon())
    }

    @Test fun aChartOfTheLedgerBeforeItChangedIsNotShownAndTheNewOneIsCalculated() {
        drawThePortfolioChart()
        held.invalidate()
        calculate()
        assertEquals("Nothing is redrawn for the earlier ledger", 0, renders)
        assertNull(held.portfolioAllTime())

        assertTrue(texts(drawThePortfolioChart()).contains("Подготавливаем историю…"))
        calculate()
        assertEquals(1, renders)
        assertNotNull(held.portfolioAllTime())
    }

    @Test fun aChartOfTheAccountBeforeItChangedIsNotShownAndTheNewOneIsCalculated() {
        drawThePortfolioChart()
        held.resetAccount()
        calculate()
        assertEquals("Nothing is redrawn for the earlier account", 0, renders)
        assertNull(held.portfolioAllTime())

        assertTrue(texts(drawThePortfolioChart()).contains("Подготавливаем историю…"))
        calculate()
        assertEquals(1, renders)
        assertNotNull(held.portfolioAllTime())
    }

    /** What was put in on the chart now, in euros at [rate] for a dollar today. */
    private fun putIn(rate: Double) = held.portfolioAllTime()!!.points.last().invested * rate

    /**
     * The chart is counted again in another display currency, at another rate today, and with other rates of past
     * days; meanwhile the one before stays on screen. 0.5 BTC bought for $30 000 on a day when a dollar was 0.8 euro
     * is €24 000 at any rate today, once the rates of past days are had.
     */
    @Test fun aChartIsCountedAgainForAnotherCurrencyRateOrRatesOfPastDays() {
        drawThePortfolioChart()
        calculate()
        val dollars = held.portfolioAllTime()
        drawThePortfolioChart()
        calculate()
        assertEquals("Nothing changed: counted once", 1, renders)
        assertSame(dollars, held.portfolioAllTime())
        assertEquals(30_000.0, putIn(1.0), 0.005)

        display = DisplayLedger.Display("EUR", 0.9, LocalDate.now()) { null }
        assertFalse(texts(drawThePortfolioChart()).contains("Подготавливаем историю…"))
        calculate()
        assertEquals(2, renders)
        assertEquals("Without the rates of past days, today's", 27_000.0, putIn(0.9), 0.005)

        display = DisplayLedger.Display("EUR", 0.9, LocalDate.now()) { 0.8 }
        dayRates++
        drawThePortfolioChart()
        calculate()
        assertEquals(3, renders)
        assertEquals(24_000.0, putIn(0.9), 0.005)

        display = DisplayLedger.Display("EUR", 0.95, LocalDate.now()) { 0.8 }
        drawThePortfolioChart()
        calculate()
        assertEquals(4, renders)
        assertEquals(24_000.0, putIn(0.95), 0.005)

        display = DisplayLedger.Display("GBP", 0.95, LocalDate.now()) { 0.8 }
        drawThePortfolioChart()
        calculate()
        assertEquals("Another currency at the same numbers", 5, renders)
    }

    @Test fun aChartThatLeftTheScreenIsNotKept() {
        drawThePortfolioChart()
        held.beforeRender()
        held.afterRender()
        calculate()
        assertEquals("A page without the chart is not redrawn", 0, renders)
        assertNull(held.portfolioAllTime())
    }

    @Test fun periodAndChartTypeSwitchesAreRemembered() {
        assertEquals(PerformanceSeries.H_ALL, history.horizon())
        val p = panel()
        p.addView(drawn(history.card("bitcoin", emptyList())))
        assertTrue("Coin chart types", shownTexts(p).containsAll(listOf("Цена", "Стоимость", "Прибыль")))
        assertTrue(UiNodes.find(p, "Период: 7д")!!.click())
        assertEquals("7d", history.horizon())
        assertTrue(UiNodes.find(p, "График: Прибыль")!!.click())
        assertEquals("PROFIT", prefs.getString("chartCoin", null))
        assertNull("The portfolio's choice is separate", prefs.getString("chartPortfolio", null))
        // Each switch redraws; a chart calculation finishing in the background may add one more.
        assertTrue("Each switch redraws", renders >= 2)
        history.setHorizon("10y")
        assertEquals("An unknown period is ignored", "7d", history.horizon())
        prefs.edit().putString("chartPortfolio", "PROFIT").putBoolean("profitPercent", true).commit()
        history.loadPreferences()
        val q = panel()
        q.addView(drawn(history.card(null, emptyList())))
        assertNotNull("Profit in percent is selected", UiNodes.find(shown(q), "Единицы прибыли: %, выбрано"))
    }

    /**
     * Before 3.0 the chart types offered included the return and the bars («Периоды»), saved by name; the bars
     * are gone from the app since. A saved name no longer offered leaves the default chart.
     */
    @Test fun aSavedChartTypeNoLongerOfferedLeavesTheDefault() {
        prefs.edit().putString("chartPortfolio", "BARS").putString("chartCoin", "BARS").commit()
        history.loadPreferences()
        val portfolio = panel()
        portfolio.addView(drawn(history.card(null, emptyList())))
        assertNotNull(UiNodes.find(shown(portfolio), "График: Стоимость, выбрано"))
        val coin = panel()
        coin.addView(drawn(history.card("bitcoin", emptyList())))
        assertNotNull(UiNodes.find(shown(coin), "График: Цена, выбрано"))
        prefs.edit().putString("chartPortfolio", "RETURN").commit()
        history.loadPreferences()
        val again = panel()
        again.addView(drawn(history.card(null, emptyList())))
        assertNotNull(UiNodes.find(shown(again), "График: Стоимость, выбрано"))
    }

    @Test fun retryWaitsForTheApiLimit() {
        val downloads = history.downloads()
        assertTrue(downloads.retry())
        fun set(name: String, value: Any) = HistoryDownloads::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(downloads, value)
        set("historyStatus", AutomaticHistory.Status.LIMIT)
        set("historyRetryAt", System.currentTimeMillis() + 3_600_000L)
        assertFalse(downloads.retry())
        history.resetAccount()
        assertTrue("Another account starts without the limit", downloads.retry())
        assertTrue(downloads.daily().isEmpty())
    }

    private companion object {
        /** The periods offered, in order. */
        val PERIODS = listOf("24ч", "7д", "1м", "3м", "1г", "3г", "Всё")
    }
}
