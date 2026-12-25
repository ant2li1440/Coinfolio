package com.coinfolio.portfolio

import android.content.SharedPreferences
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.data.AutomaticHistory
import com.coinfolio.portfolio.domain.Benchmark
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.PagePart
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.function.BooleanSupplier
import java.util.function.LongSupplier
import kotlin.math.roundToInt
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
    private var quotes = mapOf("bitcoin" to 68400.0)

    /** What the exchanges price [WATCHED] at, and when they were read; null while none holds it. */
    private var heldPrice: HistoryCharts.Held? = null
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
        override fun quotes() = quotes
        override fun quoteTime() = 1_770_000_000_000L
        override fun symbols(ids: List<String>) = ids.joinToString(", ") { it.uppercase() }
        override fun chart() = chartPanel
        override fun preferences() = prefs
        override fun render() { renders++ }
        override fun requestRender() { renders++ }
        override fun toast(message: String) {}
        override fun display() = display
        override fun dayRatesRevision() = dayRates
        override fun held(coin: String) = heldPrice.takeIf { coin == WATCHED }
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

    /** [held] counts its charts at noon of [STRETCH_DAY], whatever the day the test runs on. */
    private fun holdTheClock() {
        val noon = LocalDate.parse(STRETCH_DAY).toEpochDay() * DAY_MS + NOON_MS
        HistoryCharts::class.java.getDeclaredField("chartClock").apply { isAccessible = true }
            .set(held, LongSupplier { noon })
    }

    /** The period chosen in the row of periods of [page]; null when none is. */
    private fun chosen(page: View) = PERIODS.firstOrNull { UiNodes.find(page, "Период: $it, выбрано") != null }

    /**
     * Two fingers stretch the chart on screen in its place: twice as far apart they leave a quarter of the days,
     * none of the periods is the chosen one, and the page is not drawn again. A period chosen shows it again.
     */
    @Test fun twoFingersStretchTheChartInItsPlace() {
        holdTheClock()
        assertFalse("No chart on screen to stretch", held.zoom(2f, TODAY, TODAY))
        drawThePortfolioChart()
        calculate()
        val card = held.card(null, emptyList())
        val page = shown(panel().apply { addView(drawn(card)) })
        val whole = held.portfolioAllTime()!!.days()
        val before = card.block
        assertNotNull(before)
        assertEquals("Всё", chosen(page))
        assertFalse("Nothing longer than all", held.zoom(.5f, TODAY, TODAY))
        assertSame("The chart stays", before, card.block)

        renders = 0
        held.zoom(2f, TODAY, TODAY)
        assertEquals("A quarter of the days", (whole / 4.0).roundToInt(), held.window())
        assertEquals("The period chosen before is kept for later", PerformanceSeries.H_ALL, held.horizon())
        shadowOf(Looper.getMainLooper()).idle()
        assertNotSame("Another chart in the panel", before, card.block)
        assertNull("No period is the chosen one", chosen(page))
        assertTrue("The chart is drawn", UiNodes.all(page).any { it.description.startsWith("График стоимости") })
        assertEquals("The page is not drawn again", 0, renders)

        assertTrue(UiNodes.find(page, "Период: 1м")!!.click())
        assertEquals("A period chosen is shown, not the days", 0, held.window())
        assertEquals("1m", held.horizon())
        assertEquals("And draws the page again", 1, renders)
    }

    /**
     * A chart stretched over a longer history and then shown for a shorter one shows all of the shorter: «Всё» is
     * the chosen period, though the days are kept for the longer history.
     */
    @Test fun aChartStretchedPastTheHistoryShownIsTheWholeOfIt() {
        holdTheClock()
        drawThePortfolioChart()
        calculate()
        val whole = held.portfolioAllTime()!!.days()
        fun page() = shown(panel().apply { addView(drawn(held.card(null, emptyList()))) })
        held.setWindow(whole - 1)
        assertNull("A day less than all: none of the periods", chosen(page()))
        held.setWindow(whole + LONGER_BY)
        val page = page()
        assertEquals("Всё", chosen(page))
        assertEquals("The days are kept", whole + LONGER_BY, held.window())
        assertTrue("The chart is drawn", UiNodes.all(page).any { it.description.startsWith("График стоимости") })
    }

    /**
     * Fingers spread on leave 7 days at the least, the 7 day period; spread farther still, they step to the 24
     * hours, and pinched together over those, back to the 7 days: the page is drawn again at each of the two.
     */
    @Test fun pastSevenDaysTwoFingersStepToThe24HoursAndBack() {
        holdTheClock()
        drawThePortfolioChart()
        calculate()
        val card = held.card(null, emptyList())
        val page = shown(panel().apply { addView(drawn(card)) })
        renders = 0
        var moves = 0
        while (held.horizon() != "7d" && moves++ < MOVES) held.zoom(SMALL_MOVE, TODAY, TODAY)
        assertEquals("7d", held.horizon())
        assertEquals(0, held.window())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("7д", chosen(page))
        assertEquals("All the way in its place", 0, renders)

        assertFalse("A little farther: still 7 days", held.zoom(SMALL_MOVE, TODAY, TODAY))
        assertEquals("7d", held.horizon())
        assertTrue("Half of them: the 24 hours, felt", held.zoom(1.5f, TODAY, TODAY))
        assertEquals("1d", held.horizon())
        assertEquals("The page is drawn again for the hours", 1, renders)
        assertFalse("Nothing shorter", held.zoom(2f, TODAY, TODAY))
        assertTrue("Twice as long: the days again, felt", held.zoom(.7f, TODAY, TODAY))
        assertEquals("7d", held.horizon())
        assertEquals(2, renders)
    }

    /**
     * With the portfolio's chart comes what its money would have made in Bitcoin alone and in Ethereum alone, for
     * «Аналитика»: $30 000 on 1 October 2025 at bitcoin's close of that day, 42 600, is 0.7042… BTC, at 68 400 now;
     * at ethereum's close of 1 630 it is 18.40… ETH, at their last close of 2 995, as the portfolio has no price of a
     * coin it does not hold. Both own up to a price that is not of this hour. Counted with the chart: a ledger that
     * changed is compared with nothing until its chart is counted anew.
     */
    @Test fun withThePortfoliosChartComesWhatItsMoneyWouldHaveMadeInBitcoinAndEthereum() {
        holdTheClock()
        val closes = mapOf(
            "bitcoin" to closes(WHOLE - 1, price = ::bitcoin),
            "ethereum" to closes(WHOLE - 1) { ETH_NOW - ETH_STEP * it },
        )
        HistoryDownloads::class.java.getDeclaredField("dailyHistory").apply { isAccessible = true }
            .set(held.downloads(), closes)
        held.invalidate()
        assertEquals("Nothing before the chart is counted", emptyList<Benchmark>(), held.benchmarks())
        drawThePortfolioChart()
        calculate()

        val compared = held.benchmarks()
        assertEquals(listOf("bitcoin", "ethereum"), compared.map { it.coin })
        assertEquals(30_000.0 / 42_600.0 * 68_400.0 - 30_000.0, compared[0].result, 1e-6)
        assertEquals(30_000.0 / 1_630.0 * 2_995.0 - 30_000.0, compared[1].result, 1e-6)
        assertEquals(listOf(true, true), compared.map { it.estimated })

        held.invalidate()
        assertEquals("The ledger changed", emptyList<Benchmark>(), held.benchmarks())
    }

    /**
     * With the portfolio's chart come the months of its result, for «Аналитика». Half a bitcoin bought for $30 000
     * on 1 October 2025 closed October at 45 600 a coin, $7 200 under what was paid; each month after it added half
     * of the hundred dollars a day bitcoin rose; and July, at noon of its second day, has taken $700: bitcoin is
     * 68 400 now and closed June at 69 800. Summed they are the result now, $4 200. Counted with the chart: a
     * ledger that changed has no months until its chart is counted anew.
     */
    @Test fun withThePortfoliosChartComeTheMonthsOfItsResult() {
        holdTheClock()
        downloaded(closes(WHOLE - 1, price = ::bitcoin), "bitcoin")
        assertEquals("Nothing before the chart is counted", emptyList<MonthProfit>(), held.months())
        drawThePortfolioChart()
        calculate()

        val added = listOf(-7_200.0, 1_500.0, 1_550.0, 1_550.0, 1_400.0, 1_550.0, 1_500.0, 1_550.0, 1_500.0, -700.0)
        val expected = added.mapIndexed { index, profit ->
            val month = YearMonth.of(2025, 10).plusMonths(index.toLong())
            MonthProfit(month.year, month.monthValue, profit, false)
        }
        val months = held.months()
        assertEquals(expected.map { it.copy(profit = 0.0) }, months.map { it.copy(profit = 0.0) })
        expected.zip(months).forEach { (wanted, month) -> assertEquals("$wanted", wanted.profit, month.profit, 1e-6) }
        assertEquals(4_200.0, months.sumOf { it.profit }, 1e-6)
        assertEquals(held.portfolioAllTime()!!.lastValued()!!.profit()!!, months.sumOf { it.profit }, 1e-6)

        held.invalidate()
        assertEquals("The ledger changed", emptyList<MonthProfit>(), held.months())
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

    /** Noon of [STRETCH_DAY], where [holdTheClock] stops [held]'s clock. */
    private val noon = LocalDate.parse(STRETCH_DAY).toEpochDay() * DAY_MS + NOON_MS

    /** [held] has these daily closes of [coin], as a download leaves them, and counts its charts anew. */
    private fun downloaded(closes: Map<String, Double>, coin: String = WATCHED) {
        HistoryDownloads::class.java.getDeclaredField("dailyHistory").apply { isAccessible = true }
            .set(held.downloads(), mapOf(coin to closes))
        held.invalidate()
    }

    /** The day [back] days before [STRETCH_DAY], as the chart's readout writes a day. */
    private fun day(back: Int) =
        LocalDate.parse(STRETCH_DAY).minusDays(back.toLong()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))

    /** The close of bitcoin [back] days before [STRETCH_DAY]: a hundred dollars less each day back. */
    private fun bitcoin(back: Int) = BTC_NOW - BTC_STEP * back

    /** What the readout says of the portfolio's value at the close of that day: half a bitcoin. */
    private fun valued(back: Int) = "Стоимость ${Formats.money(.5 * bitcoin(back))}"

    /**
     * Two fingers spread between the ends of the chart leave the days around them on it: the chart ends before
     * today, at the close of its last day, and none of the periods is the chosen one. Moved sideways, the fingers
     * slide the days. All in the chart's place: the page is not drawn again until a period is chosen, which shows
     * the last days again.
     */
    @Test fun twoFingersOverThePastLeaveThePastOnTheChartAndSlideIt() {
        holdTheClock()
        downloaded(closes(WHOLE - 1, price = ::bitcoin), "bitcoin")
        drawThePortfolioChart()
        calculate()
        val card = held.card(null, emptyList())
        val page = shown(panel().apply { addView(drawn(card)) })
        assertEquals(WHOLE, held.portfolioAllTime()!!.days())
        assertTrue("${words(page)}", words(page).any { it.startsWith("Сейчас") })
        renders = 0

        // 0.4 along the 275 days: 164.4 days ago. A quarter of the days around it end 123.75 days ago.
        assertFalse("Three months are passed, but not the last ones: not felt", held.zoom(2f, .4f, .4f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("275 / 4, rounded", 69, held.window())
        assertEquals(124, held.back())
        assertEquals("The period chosen before is kept for later", PerformanceSeries.H_ALL, held.horizon())
        assertNull("No period is the chosen one", chosen(page))
        var shown = words(page)
        assertTrue("The close of the last day: $shown", shown.contains(day(124)))
        assertTrue("$shown", shown.any { it.startsWith(valued(124)) })
        assertFalse("Not now: $shown", shown.any { it.startsWith("Сейчас") })
        assertTrue("The chart is drawn", UiNodes.all(page).any { it.description.startsWith("График стоимости") })

        // A tenth of the chart to the right: 6.8 days earlier.
        held.zoom(1f, .4f, .5f)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(69, held.window())
        assertEquals(131, held.back())
        shown = words(page)
        assertTrue("$shown", shown.contains(day(131)))
        assertTrue("$shown", shown.any { it.startsWith(valued(131)) })
        assertEquals("The page is not drawn again", 0, renders)

        assertTrue(UiNodes.find(page, "Период: 1м")!!.click())
        assertEquals("A period chosen is shown, not the days", 0, held.window())
        assertEquals("And it ends today", 0, held.back())
        assertEquals("1m", held.horizon())
        assertEquals(1, renders)
    }

    /**
     * Days of the past are shown again when the page is drawn again (the screen turned, the app came back). Over a
     * history that does not go so far back they are its first days, and days that are all of it are «Всё».
     */
    @Test fun daysOfThePastAreShownAgainWhenThePageIsDrawnAgain() {
        holdTheClock()
        downloaded(closes(WHOLE - 1, price = ::bitcoin), "bitcoin")
        drawThePortfolioChart()
        calculate()
        fun page() = shown(panel().apply { addView(drawn(held.card(null, emptyList()))) })
        held.setWindow(30)
        held.setBack(100)
        var page = page()
        assertNull(chosen(page))
        assertTrue("${words(page)}", words(page).contains(day(100)))
        assertTrue("${words(page)}", words(page).any { it.startsWith(valued(100)) })

        held.setBack(WHOLE + LONGER_BY)
        page = page()
        assertNull(chosen(page))
        assertTrue("The 30th day of the history: ${words(page)}", words(page).contains(day(WHOLE - 30)))
        assertEquals("The days are kept", WHOLE + LONGER_BY, held.back())

        held.setWindow(WHOLE + LONGER_BY)
        page = page()
        assertEquals("Всё", chosen(page))
        assertTrue("All of it ends now: ${words(page)}", words(page).any { it.startsWith("Сейчас") })
    }

    /** A close for each of the [days] days before [STRETCH_DAY] but those [without]: [price] of how far back it is. */
    private fun closes(days: Int, without: IntRange = IntRange.EMPTY, price: (Int) -> Double) =
        (1..days).filter { it !in without }.associate { back ->
            LocalDate.parse(STRETCH_DAY).minusDays(back.toLong()).toString() to price(back)
        }

    /** A page with [held]'s chart of [WATCHED], a coin the portfolio has no records of, drawn and on screen. */
    private fun drawTheWatchedChart(): View {
        held.beforeRender()
        val page = panel().apply { addView(drawn(held.card(WATCHED, emptyList()))) }
        held.afterRender()
        return shown(page)
    }

    private fun words(page: View) = UiNodes.texts(page).map { it.value }

    /**
     * A coin the portfolio has no records of (an exchange holds it alone) has the chart of its price, whatever chart
     * was chosen for coins, and no chart types to choose from: its last point is the price its exchanges give, and
     * a point says how the price has changed over the period, nothing of a value or a result.
     */
    @Test fun aCoinWithoutRecordsHasTheChartOfItsPriceAlone() {
        holdTheClock()
        prefs.edit().putString("chartCoin", "PROFIT").putBoolean("profitPercent", true).commit()
        held.loadPreferences()
        // 500 a hundred days ago, a dollar more each day; 625 now.
        downloaded(closes(100) { 600.0 - it })
        heldPrice = HistoryCharts.Held(625.0, noon - 60_000)

        assertTrue(words(drawTheWatchedChart()).contains("Подготавливаем историю…"))
        calculate()
        val page = drawTheWatchedChart()
        val shown = words(page)
        assertTrue("The periods are offered: $shown", shown.containsAll(PERIODS))
        assertEquals("No chart types to choose from", emptyList<String>(), shown.filter { it in TYPES })
        assertEquals(emptyList<String>(), UiNodes.all(page).map { it.description }.filter { it.startsWith("График: ") })
        assertTrue("Now, at the exchanges' price: $shown", shown.contains(Formats.unitPrice(625.0)))
        assertTrue(shown.contains("Изменение цены за период ${Formats.signedPercent(25.0)}"))
        assertTrue(shown.contains(ABOUT_PRICES))
        assertEquals(
            listOf("График цены монеты. Коснитесь графика или используйте стрелки, чтобы выбрать дату."),
            UiNodes.all(page).map { it.description }.filter { it.startsWith("График") },
        )
        assertTrue("Nothing is missing: $shown", shown.none { it.startsWith("Нет ") || it.startsWith("Пропуски") })
        assertFalse("$shown", shown.contains("За выбранный период пока нет котировок"))
        assertTrue("$shown", shown.contains("Источники: Binance, Coinbase, CoinGecko · дни по UTC"))

        // A period: the change is counted from its first day (594 six days ago).
        assertTrue(UiNodes.find(page, "Период: 7д")!!.click())
        val week = words(drawTheWatchedChart())
        assertTrue("$week", week.contains("Изменение цены за период ${Formats.signedPercent(100 * (625.0 / 594 - 1))}"))
    }

    /** Two fingers stretch the chart of prices as they do any other: it stays the chart of the price. */
    @Test fun twoFingersStretchTheChartOfPricesInItsPlace() {
        holdTheClock()
        downloaded(closes(100) { 600.0 - it })
        heldPrice = HistoryCharts.Held(625.0, noon - 60_000)
        drawTheWatchedChart()
        calculate()
        val page = drawTheWatchedChart()
        renders = 0
        held.zoom(2f, TODAY, TODAY)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("A quarter of the 101 days", 25, held.window())
        assertNull("No period is the chosen one", chosen(page))
        assertTrue(UiNodes.all(page).any { it.description.startsWith("График цены монеты.") })
        assertEquals(emptyList<String>(), words(page).filter { it in TYPES })
        // 576 is the close of 24 days ago, the first of the 25 days.
        val change = Formats.signedPercent(100 * (625.0 / 576 - 1))
        assertTrue("${words(page)}", words(page).contains("Изменение цены за период $change"))
        assertEquals("The page is not drawn again", 0, renders)
    }

    /**
     * The price the portfolio has of the coin itself comes before the exchanges', and one older than six hours is
     * said to be the last known; without either the last close is, carried to now.
     */
    @Test fun theLastPointOfTheChartOfPricesIsThePortfoliosQuoteThenTheExchangesThenTheLastClose() {
        holdTheClock()
        downloaded(closes(100) { 600.0 - it })
        heldPrice = HistoryCharts.Held(625.0, noon - 60_000)
        // The portfolio's quotes are of February (the host's quote time): months older than the clock.
        quotes = mapOf("bitcoin" to 68400.0, WATCHED to 700.0)
        drawTheWatchedChart()
        calculate()
        val own = words(drawTheWatchedChart())
        assertTrue("$own", own.contains(Formats.unitPrice(700.0)))
        val carried = "Изменение цены за период ${Formats.signedPercent(40.0)}\nПо последней известной цене"
        assertTrue("$own", own.contains(carried))

        // The exchanges read another price: the chart is counted again and shows it.
        quotes = mapOf("bitcoin" to 68400.0)
        heldPrice = HistoryCharts.Held(650.0, noon - 30_000)
        drawTheWatchedChart()
        calculate()
        val theirs = words(drawTheWatchedChart())
        assertTrue("$theirs", theirs.contains(Formats.unitPrice(650.0)))
        assertTrue("$theirs", theirs.contains("Изменение цены за период ${Formats.signedPercent(30.0)}"))

        heldPrice = null
        drawTheWatchedChart()
        calculate()
        val close = words(drawTheWatchedChart())
        assertTrue("Yesterday's close, carried: $close", close.contains(Formats.unitPrice(599.0)))
    }

    /** Without a price of any day and of now the coin has no chart, and the panel says there are no quotes. */
    @Test fun aCoinWithoutRecordsAndWithoutPricesSaysThereAreNoQuotes() {
        holdTheClock()
        drawTheWatchedChart()
        calculate()
        val page = drawTheWatchedChart()
        assertTrue("${words(page)}", words(page).contains("За выбранный период пока нет котировок"))
        assertEquals(emptyList<String>(), UiNodes.all(page).map { it.description }.filter { it.startsWith("График") })
        assertEquals(emptyList<String>(), words(page).filter { it.startsWith("Нет цены") })
        assertEquals(emptyList<String>(), words(page).filter { it in TYPES })
    }

    /**
     * Under the chart of prices the gaps are said without a coin's name and without a word of value: closes missing
     * for up to seven days are filled with the last one, and the days after those have no price.
     */
    @Test fun theGapsOfTheChartOfPricesAreSaidUnderIt() {
        holdTheClock()
        heldPrice = HistoryCharts.Held(625.0, noon - 60_000)
        downloaded(closes(100, without = 20..24) { 600.0 - it })
        drawTheWatchedChart()
        calculate()
        val filled = words(drawTheWatchedChart())
        assertTrue("$filled", filled.contains("Пропуски до 7 дней заполнены последней известной ценой."))
        assertEquals(emptyList<String>(), filled.filter { it.startsWith("Нет ") })

        downloaded(closes(100, without = 20..39) { 600.0 - it })
        drawTheWatchedChart()
        calculate()
        val missing = words(drawTheWatchedChart())
        assertTrue("$missing", missing.contains("Нет цены за 13 дн. — на графике разрыв."))
        assertEquals(emptyList<String>(), missing.filter { it.startsWith("Пропуски") || it.contains("BINANCECOIN") })
    }

    /** A coin with records keeps its three charts, and its chart says so to a screen reader. */
    @Test fun aCoinWithRecordsKeepsItsChartsWhateverTheExchangesHold() {
        holdTheClock()
        heldPrice = HistoryCharts.Held(625.0, noon - 60_000)
        held.beforeRender()
        val waiting = shown(panel().apply { addView(drawn(held.card("bitcoin", emptyList()))) })
        assertEquals(TYPES, words(waiting).filter { it in TYPES })
        calculate()
        held.beforeRender()
        val page = shown(panel().apply { addView(drawn(held.card("bitcoin", emptyList()))) })
        assertEquals(TYPES, words(page).filter { it in TYPES })
        assertTrue(UiNodes.all(page).any { it.description.startsWith("График цены монеты с ценой безубыточности") })
        assertEquals(emptyList<String>(), words(page).filter { it.startsWith("Изменение цены") || it == ABOUT_PRICES })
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

        /** A day the stretched charts are counted on: 275 days from the purchase, none of the periods' days. */
        const val STRETCH_DAY = "2026-07-02"

        /** The days of the history on [STRETCH_DAY]: from the purchase of 1 October 2025. */
        const val WHOLE = 275

        /** The closes of bitcoin: what the day before [STRETCH_DAY] would close at, and how much less each day back. */
        const val BTC_NOW = 70_000.0
        const val BTC_STEP = 100

        /** The closes of ethereum, likewise: five dollars less each day back. */
        const val ETH_NOW = 3_000.0
        const val ETH_STEP = 5

        /** Fingers at the right end of the chart: its last day stays where it is. */
        const val TODAY = 1f
        const val DAY_MS = 86_400_000L
        const val NOON_MS = 43_200_000L

        /** The fingers a twentieth farther apart, and more such moves than 275 days need to come down to 7. */
        const val SMALL_MOVE = 1.05f
        const val MOVES = 200

        /** Days more than the history has. */
        const val LONGER_BY = 100

        /** A coin the portfolio has no purchase and no operation of. */
        const val WATCHED = "binancecoin"

        /** The chart types a coin with records has to choose from. */
        val TYPES = listOf("Цена", "Стоимость", "Прибыль")
        const val ABOUT_PRICES =
            "Цена монеты за период. Покупок этой монеты в портфеле нет, поэтому безубыточности и результата нет."
    }
}
