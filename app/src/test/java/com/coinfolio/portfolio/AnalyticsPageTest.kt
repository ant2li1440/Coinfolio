package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.analytics.AnalyticsPlace
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.PageView
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.YearMonth
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * «Аналитика»: the page before and after the ledger loads, its tabs and what each shows, updates in place,
 * preparing it ahead, and the coins' logos in its coin table.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AnalyticsPageTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var ready = true
    private var showing = true
    private var home = true
    private var touching = false
    private val charts = mutableListOf<PagePart>()

    /** What each month added to the portfolio's result, as the charts would have counted it. */
    private var months = emptyList<MonthProfit>()

    /** Where the portfolio's value is held, as the home page's assets would have counted it. */
    private var places = emptyList<AnalyticsPlace>()
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val snapshot =
        PortfolioAnalytics.calculate(Portfolio.holdings(buys), mapOf("bitcoin" to 68400.0), emptyMap())
    private val model = ViewModelProvider(activity)[AnalyticsViewModel::class.java]

    /** Where the page's coin table takes the coins' logos from; set before the page is first used. */
    private var logos = CoinLogoLoader(activity)

    private val page by lazy {
        AnalyticsPage(activity, kit, logos, MainTimers(activity), object : AnalyticsPage.Host {
            override fun ledgerReady() = ready
            override fun amountsHidden() = false
            override fun snapshot() = snapshot
            override fun model() = model
            override fun asset(coin: String) = Portfolio.asset(coin)
            override fun portfolioAllTime(): PerformanceSeries.Frame? = null
            override fun months() = months
            override fun places() = places
            override fun showing() = showing
            override fun home() = home
            override fun touching() = touching
            override fun eye() = HeadingEye(EyeLook(false, false, 0)) {}
            override fun history(title: String, top: Int, shown: BooleanSupplier): PagePart = object : PagePart {
                @Composable
                override fun Content() {
                    if (shown.asBoolean) BasicText(title)
                }
            }.also { charts += it }
            override fun openAsset(coin: String) {}
        })
    }

    @Before fun english() = AppLanguage.use(false)

    /**
     * The activity goes and its pending Compose frames run: a frame left scheduled at the end of a test
     * keeps the next Compose test in this JVM from ever going idle.
     */
    @After fun close() {
        controller.pause().stop().destroy()
        idleFor(500)
        logos.close()
    }

    /**
     * The texts under [v] as they are on the page, whether a TextView or Compose shows them: in drawing order, but
     * for the row of tabs, which is drawn over what follows it (it stays in sight as the page scrolls) and so is met
     * last; here it is where it stands, under the page's title.
     */
    private fun texts(v: View): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        val met = UiNodes.texts(v).map { it.value }
        val row = AnalyticsTabs.TITLES.map { Texts.get(activity, it) }
        return if (met.takeLast(row.size) == row) met.take(1) + row + met.drop(1).dropLast(row.size) else met
    }

    /**
     * The page as the frame draws it, on [tab]: its parts in one Compose view, a new one each time it is drawn.
     */
    private fun shown(tab: Int = AnalyticsTabs.OVERVIEW): PageView {
        model.tab = tab
        val parts = mutableListOf<PagePart>()
        page.addTo(parts)
        val view = partsView(activity, parts)
        activity.setContentView(view)
        shadowOf(Looper.getMainLooper()).idle()
        drawn = view
        return view
    }

    /** A tap on the tab named [title] of the page drawn in [content]. */
    private fun open(content: View, title: String) {
        UiNodes.find(content, title)!!.click()
    }

    /** The page last drawn by [shown]. */
    private var drawn: View? = null

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun decor() = activity.window.decorView as ViewGroup

    @Test fun beforeTheLedgerLoadsOnlyTheTitleAndAWaitAreShown() {
        ready = false
        val content = shown()
        assertEquals(listOf("Аналитика", "Загружаем портфель…"), texts(content))
        assertTrue(charts.isEmpty())
        assertFalse(page.refreshInPlace())
    }

    @Test fun theTabsSummaryChartAndDetailsFollowTheTitle() {
        val content = shown()
        val compose = page.analyticsHost()
        assertEquals(5, content.parts.size)
        assertSame(compose.tabs, content.parts[1])
        assertSame(compose.summary, content.parts[2])
        assertSame("The history goes between them", charts.single(), content.parts[3])
        assertSame(compose.details, content.parts[4])
    }

    /**
     * Each tab is a short page of its own: the overview has the result and its figures, «Динамика» the history and
     * the months, «Состав» the allocation and the places, «Монеты» the contribution and the table; nothing of
     * another tab is on the page. A tap on a tab opens it, and the page stays the one shown.
     */
    @Test fun eachTabShowsItsOwnPartOfThePage() {
        months = listOf(MonthProfit(2026, 5, -800.0, false), MonthProfit(2026, 6, 5_000.0, false))
        places = listOf(AnalyticsPlace(null, 60_000.0, 49.6247), AnalyticsPlace("Binance", 60_907.5, 50.3753))
        val content = shown()
        val titles = mapOf(
            "Обзор" to listOf("РЕЗУЛЬТАТ ПОРТФЕЛЯ"),
            "Динамика" to listOf("История портфеля", "Прибыль по месяцам"),
            "Состав" to listOf("Распределение", "Где лежит"),
            "Монеты" to listOf("Вклад в результат", "Монеты"),
        )
        val every = titles.values.flatten()
        assertEquals(titles.keys.toList(), texts(content).subList(1, 1 + titles.size))
        titles.entries.forEachIndexed { index, (tab, own) ->
            if (index > 0) open(content, tab)
            idleFor(FRAME)
            // Without the row of tabs: «Монеты» is both a tab and the title of the coins' table.
            val under = texts(content).drop(1 + titles.size)
            assertEquals("On «$tab»", own, under.filter { it in every })
            assertEquals(index, model.tab)
            val chosen = UiNodes.all(content, true).filter { it.selected && it.description in titles.keys }
            assertEquals("The tab open is the one said as chosen", listOf(tab), chosen.map { it.description })
            assertTrue("The page is still the one shown", page.analyticsHost().isShowing)
        }
        open(content, "Обзор")
        idleFor(FRAME)
        assertTrue("РЕЗУЛЬТАТ ПОРТФЕЛЯ" in texts(content))
    }

    /**
     * Which tab is open is kept for the page drawn again and for the same account's screen made again; another
     * account starts from the overview.
     */
    @Test fun theTabOpenIsKeptUntilAnotherAccount() {
        shown(AnalyticsTabs.COINS)
        val parts = mutableListOf<PagePart>()
        page.addTo(parts)
        assertEquals(AnalyticsTabs.COINS, model.tab)
        page.reset(true)
        assertEquals("The same account, its screen made again", AnalyticsTabs.COINS, model.tab)
        assertNull("Its figures are counted anew", model.data)
        page.reset(false)
        assertEquals(AnalyticsTabs.OVERVIEW, model.tab)
    }

    /**
     * A portfolio without a coin: the tabs of the coins say so rather than be blank; the overview has its figures
     * and «Динамика» the history's own word.
     */
    @Test fun aTabWithNothingToShowSaysSo() {
        val none = PortfolioAnalytics.calculate(Portfolio.holdings(emptyList()), emptyMap(), emptyMap())
        val content = shown(AnalyticsTabs.COMPOSITION)
        page.analyticsHost().update(AnalyticsViewModel.state(none, { Portfolio.asset(it) }, false, null), kit.palette)
        idleFor(FRAME)
        assertEquals(listOf(EMPTY), texts(content).drop(TABS_END))
        open(content, "Монеты")
        idleFor(FRAME)
        assertEquals(listOf(EMPTY), texts(content).drop(TABS_END))
        for (other in listOf("Обзор", "Динамика")) {
            open(content, other)
            idleFor(FRAME)
            assertFalse("Not on «$other»", EMPTY in texts(content))
        }
    }

    /**
     * Four months that sum to the result ($4 200): October 2025 +$500, November +$1 500 and December −$3 000 (a coin
     * had no price at the end of November) and January 2026 +$5 200. Under the chart, «Прибыль по месяцам» says
     * which months its bars show and what they made together, has a bar a month with its name under it (the year
     * under the first and under January) and a word on how two fingers show other months, then a line for each
     * month of the calendar the history has (January first) and a column a year: each amount is said with its
     * month, a year's total with its year, the bars as one thing with the months they show, and «≈» is explained.
     */
    @Test fun eachMonthStandsUnderItsYearWithTheYearsTotal() {
        months = listOf(
            MonthProfit(2025, 10, 500.0, false), MonthProfit(2025, 11, 1_500.0, true),
            MonthProfit(2025, 12, -3_000.0, true), MonthProfit(2026, 1, 5_200.0, false),
        )
        val content = shown(AnalyticsTabs.DYNAMICS)
        val texts = texts(content)
        val section = texts.subList(texts.indexOf("Прибыль по месяцам"), texts.size)
        val expected = listOf(
            "Прибыль по месяцам",
            "Сколько каждый месяц прибавил к результату портфеля или отнял от него; текущий месяц — на сейчас. " +
                "Новые покупки сами результат не меняют.",
            "4 месяца · окт 2025 – янв 2026", APPROXIMATE + Formats.signedMoney(4_200.0),
            "окт", "2025", "ноя", "дек", "янв", "2026",
            PINCH_HINT,
            "янв", "окт", "ноя", "дек", "Итого",
            "2025", Formats.signedMoney(500.0), APPROXIMATE + Formats.signedMoney(1_500.0),
            APPROXIMATE + Formats.signedMoney(-3_000.0), APPROXIMATE + Formats.signedMoney(-1_000.0),
            "2026", Formats.signedMoney(5_200.0), Formats.signedMoney(5_200.0),
            "≈ — на конец этого или предыдущего месяца не у каждой монеты была цена: её результат засчитан " +
                "соседнему месяцу.",
        )
        assertEquals(expected, section)
        assertTrue("After the chart", texts.indexOf("История портфеля") < texts.indexOf("Прибыль по месяцам"))
        val said = UiNodes.descriptions(content)
        val amounts = listOf(
            "Октябрь 2025: ${Formats.signedMoney(500.0)}",
            "Ноябрь 2025: $APPROXIMATE${Formats.signedMoney(1_500.0)}",
            "Декабрь 2025: $APPROXIMATE${Formats.signedMoney(-3_000.0)}",
            "Итого за 2025: $APPROXIMATE${Formats.signedMoney(-1_000.0)}",
            "Январь 2026: ${Formats.signedMoney(5_200.0)}",
            "Итого за 2026: ${Formats.signedMoney(5_200.0)}",
        )
        assertEquals("Each month once, a year's total under it", amounts, said.filter { YEAR.containsMatchIn(it) })
        assertTrue("Столбцы по месяцам: 4 месяца · окт 2025 – янв 2026. Суммы — в таблице ниже." in said)
        assertTrue("Итого за показанные месяцы: $APPROXIMATE${Formats.signedMoney(4_200.0)}" in said)
    }

    /**
     * Months that were all counted whole need no «≈» and no word about it; two months are all the bars can show, so
     * there is no word on two fingers either.
     */
    @Test fun monthsCountedWholeAreNotCalledApproximate() {
        months = listOf(MonthProfit(2026, 5, -800.0, false), MonthProfit(2026, 6, 5_000.0, false))
        val content = shown(AnalyticsTabs.DYNAMICS)
        val texts = texts(content)
        val section = texts.subList(texts.indexOf("Прибыль по месяцам") + 2, texts.size)
        val amounts = listOf(-800.0, 5_000.0, 4_200.0).map(Formats::signedMoney)
        val over = listOf("2 месяца · май 2026 – июн 2026", amounts.last())
        assertEquals(over + listOf("май", "2026", "июн", "май", "июн", "Итого", "2026") + amounts, section)
        val said = UiNodes.descriptions(content).filter { YEAR.containsMatchIn(it) }
        assertEquals(listOf("Май 2026: ", "Июнь 2026: ", "Итого за 2026: ").zip(amounts) { of, sum -> of + sum }, said)
    }

    /**
     * Sixteen months, November 2024 to February 2026: until two fingers say otherwise the bars are of the last
     * twelve, March 2025 on, as the line over them says with what those made, with the year under the first of
     * them and under January; the table under them has every month.
     */
    @Test fun ofManyMonthsTheLastTwelveHaveBars() {
        months = (0 until MANY_MONTHS).map { YearMonth.of(2024, 11).plusMonths(it.toLong()) }
            .map { MonthProfit(it.year, it.monthValue, 100.0, false) }
        val texts = texts(shown(AnalyticsTabs.DYNAMICS))
        val section = texts.subList(texts.indexOf("Прибыль по месяцам") + 2, texts.size)
        val bars = "мар, 2025, апр, май, июн, июл, авг, сен, окт, ноя, дек, янв, 2026, фев".split(", ")
        val over = listOf("1 год · мар 2025 – фев 2026", Formats.signedMoney(1_200.0))
        assertEquals(over + bars + PINCH_HINT, section.take(over.size + bars.size + 1))
        val table = section.drop(over.size + bars.size + 1)
        assertEquals("янв, фев, мар, апр, май, июн, июл, авг, сен, окт, ноя, дек, Итого".split(", "), table.take(13))
        // The totals of 2024 (two months of $100), 2025 (twelve) and 2026 (two); no month is written as they are.
        val totals = listOf(200.0, 1_200.0, 200.0).map(Formats::signedMoney)
        assertEquals(totals, table.filter { it in totals })
    }

    /**
     * Four years, 2023 to 2026, a month each: three years share the width, and the latest three are the ones first
     * seen, from the months' names to the page's edge; the first is to their left, out of sight until the years are
     * moved, as the line under the table says.
     */
    @Test fun ofMoreThanThreeYearsTheLatestThreeAreFirstSeen() {
        months = (2023..2026).map { MonthProfit(it, 1, 700.0, false) }
        val content = shown(AnalyticsTabs.DYNAMICS)
        // Where each text is laid out, seen or not: the page is longer than the window.
        val texts = UiNodes.texts(content, whole = true)
        val names = texts.first { it.value == "Итого" }.bounds
        val seen = (2024..2026).map { columnOf(it, texts) }
        assertEquals("From the names: $seen", names.right, seen.first().left)
        assertEquals("To the page's edge: $seen", content.width, seen.last().right)
        assertTrue("In order: $seen", seen.zipWithNext().all { (left, right) -> left.right == right.left })
        assertEquals("Three years share the width: $seen", 1, seen.map { it.width() }.distinct().size)
        assertTrue("The first year is left of what is seen", columnOf(2023, texts).right <= names.right)
        assertTrue(EARLIER in texts.map { it.value })
    }

    /** Three years share the width, from the months' names to the page's edge: there is nothing to move. */
    @Test fun threeYearsAreAllSeen() {
        months = (2024..2026).map { MonthProfit(it, 1, 700.0, false) }
        val content = shown(AnalyticsTabs.DYNAMICS)
        val texts = UiNodes.texts(content, whole = true)
        val seen = (2024..2026).map { columnOf(it, texts) }
        assertEquals("From the names: $seen", texts.first { it.value == "Итого" }.bounds.right, seen.first().left)
        assertEquals("To the page's edge: $seen", content.width, seen.last().right)
        assertFalse(EARLIER in texts.map { it.value })
    }

    /**
     * Where the column of [year] is among [texts]: its number stands over it, as wide as it (the bars have a year's
     * number of their own under them, before the table's).
     */
    private fun columnOf(year: Int, texts: List<UiNodes.Text>) = texts.last { it.value == year.toString() }.bounds

    /**
     * The records and two exchanges, under «Распределение»: each place has its value and its share of the whole, the
     * largest first as they are given, and under them is what they come to together, by the name the home page gives
     * it. A screen reader says each place as one thing; the bar over them is not said.
     */
    @Test fun eachPlaceHasItsValueAndItsShareAndTheyComeToThePortfoliosValue() {
        places = listOf(
            AnalyticsPlace(null, 60_000.0, 49.6247),
            AnalyticsPlace("Binance", 50_902.5, 42.1004),
            AnalyticsPlace("OKX", 10_005.0, 8.2749),
        )
        val content = shown(AnalyticsTabs.COMPOSITION)
        val texts = texts(content)
        assertTrue("Under the coins' shares: $texts", texts.indexOf("Распределение") < texts.indexOf("Где лежит"))
        val lines = listOf(
            "Ручные записи", Formats.money(60_000.0), Formats.percent(49.6247),
            "Binance", Formats.money(50_902.5), Formats.percent(42.1004),
            "OKX", Formats.money(10_005.0), Formats.percent(8.2749),
            "Стоимость портфеля", Formats.money(120_907.5),
        )
        val from = texts.indexOf("Где лежит")
        assertEquals(listOf("Где лежит", PLACES_NOTE) + lines, texts.subList(from, from + 2 + lines.size))
        val said = UiNodes.descriptions(content).filter { name -> PLACES_SAID.any { name.startsWith("$it: ") } }
        assertEquals(
            listOf(
                "Ручные записи: ${Formats.money(60_000.0)}, ${Formats.percent(49.6247)}",
                "Binance: ${Formats.money(50_902.5)}, ${Formats.percent(42.1004)}",
                "OKX: ${Formats.money(10_005.0)}, ${Formats.percent(8.2749)}",
                "Стоимость портфеля: ${Formats.money(120_907.5)}",
            ),
            said,
        )
    }

    /** A portfolio that is all on its exchanges: the records are no line of it. */
    @Test fun aPortfolioAllOnExchangesNamesNoRecords() {
        places = listOf(AnalyticsPlace("Binance", 50_902.5, 83.5735), AnalyticsPlace("OKX", 10_005.0, 16.4265))
        val texts = texts(shown(AnalyticsTabs.COMPOSITION))
        val from = texts.indexOf("Где лежит")
        assertEquals(
            listOf("Binance", Formats.money(50_902.5), Formats.percent(83.5735), "OKX", Formats.money(10_005.0),
                Formats.percent(16.4265), "Стоимость портфеля", Formats.money(60_907.5)),
            texts.subList(from + 2, from + 10),
        )
        assertFalse("Ручные записи" in texts)
    }

    /** With all of the value in one place there is nothing to tell apart, and the page says nothing of places. */
    @Test fun withoutPlacesNothingIsSaidOfThem() {
        val texts = texts(shown(AnalyticsTabs.COMPOSITION))
        assertFalse("Где лежит" in texts)
        assertFalse("Стоимость портфеля" in texts)
        assertTrue("Распределение" in texts)
    }

    /** Before the history is counted there are no months: under the chart «Динамика» has nothing more. */
    @Test fun withoutMonthsNothingIsSaidOfThem() {
        val texts = texts(shown(AnalyticsTabs.DYNAMICS))
        assertFalse("Прибыль по месяцам" in texts)
        assertEquals("История портфеля", texts.last())
    }

    @Test fun newQuotesUpdateTheShownPageInPlaceOnly() {
        assertFalse("Nothing is shown yet", page.refreshInPlace())
        shown()
        assertTrue(page.analyticsHost().isShowing)
        assertTrue(page.refreshInPlace())
        showing = false
        assertFalse("Another tab is rebuilt as usual", page.refreshInPlace())
    }

    @Test fun theHomeScreenPreparesTheComposeScreenAheadOnce() {
        activity.setContentView(LinearLayout(activity)) // the window's lifecycle owners, as in MainActivity
        val before = decor().childCount
        touching = true
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertFalse("Not while a finger is on the screen", page.warmed())
        touching = false
        idleFor(AnalyticsPage.WARM_RETRY)
        assertTrue(page.warmed())
        assertEquals("The summary and details composed in one view in the window", before + 1, decor().childCount)
        val ahead = decor().getChildAt(before)
        assertTrue(ahead is ComposeView)
        assertEquals("Unseen", View.INVISIBLE, ahead.visibility)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, ahead.importantForAccessibility)
        assertFalse("Composed ahead is not the page shown", page.analyticsHost().isShowing)
        page.reset(false)
        assertFalse(page.warmed())
        assertEquals("Another account drops the prepared screen", before, decor().childCount)
        assertNull(ahead.parent)
    }

    @Test fun thePageShownTakesOverFromWhatWasComposedAhead() {
        activity.setContentView(LinearLayout(activity))
        val before = decor().childCount
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertTrue(page.warmed())
        val ahead = decor().getChildAt(before)
        assertTrue(ahead is ComposeView)
        shown()
        assertNull("What was composed ahead leaves the window", ahead.parent)
        assertEquals(before, decor().childCount)
        assertTrue(page.analyticsHost().isShowing)
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertEquals("Prepared once", before, decor().childCount)
    }

    @Test fun theBarsGrowOnceAndNotAgainWhenThePageIsDrawnAgain() {
        shown(AnalyticsTabs.COINS)
        val bar = page.analyticsHost().bars.at(0)
        idleFor(BARS_GROWN)
        val grown = bar.value
        assertTrue("The bar grew", grown > 0f)
        // New quotes away from the page: it is drawn again in a new view.
        shown(AnalyticsTabs.COINS)
        assertSame("The same width goes on", bar, page.analyticsHost().bars.at(0))
        idleFor(FRAME)
        assertEquals("Not grown again from nothing", grown, bar.value, 0f)
    }

    @Test fun barsHiddenWithTheAmountsGrowAgainWhenShown() {
        shown(AnalyticsTabs.COINS)
        idleFor(BARS_GROWN)
        val grown = page.analyticsHost().bars.at(0)
        val hidden = AnalyticsViewModel.state(snapshot, { coin -> Portfolio.asset(coin) }, true, null)
        page.analyticsHost().update(hidden, kit.palette)
        idleFor(FRAME)
        assertFalse("Hidden, the bar is forgotten", page.analyticsHost().bars.at(0) === grown)
    }

    /** «Глаз» set to leave the percents: the coins under «ещё N» say their shares, and not what they earned. */
    @Test fun theOtherCoinsKeepTheirPercentsAlone() {
        val coins = (1..8).map { "coin-$it" }
        val bought = coins.mapIndexed { i, coin ->
            Portfolio.Purchase("p$i", coin, 1.0, 100.0 - i, "2025-10-01", 100.0 - i)
        }
        val many = PortfolioAnalytics.calculate(Portfolio.holdings(bought), coins.associateWith { 120.0 }, emptyMap())
        shown(AnalyticsTabs.COMPOSITION)
        model.othersOpen = true
        page.analyticsHost().update(
            AnalyticsViewModel.state(many, { Portfolio.asset(it) }, true, null, percentsHidden = false), kit.palette,
        )
        idleFor(BARS_GROWN)
        val said = texts(drawn!!)
        val coin = Portfolio.asset("coin-8").symbol
        assertEquals(said.toString(), listOf(coin, "12,50%", "••••"), said.dropWhile { it != coin }.take(3))
        assertTrue(said.toString(), said.none { "$" in it })
    }

    @Test fun nothingIsPreparedAwayFromHome() {
        home = false
        page.scheduleWarm()
        idleFor(AnalyticsPage.WARM_DELAY)
        assertFalse(page.warmed())
    }

    /** The texts of the page shown, the coin table's among them, with what is due run. */
    private fun details(): List<String> = texts(drawn!!)

    @Test fun theCoinTableShowsTheCoinsLetterWhileItHasNoLogo() {
        logos.close()
        logos = CoinLogoLoader(activity).apply { close() }
        shown(AnalyticsTabs.COINS)
        assertTrue("₿" in details())
    }

    @Test fun theCoinTableShowsTheLogoInPlaceOfTheLetterOnceItIsLoaded() {
        // The logo as the loader keeps it after a download: in its cache on disk, so no network is needed.
        val cache = File(activity.cacheDir, "coinfolio-logos-v1").apply { mkdirs() }
        val logo = Bitmap.createBitmap(LOGO_PIXELS, LOGO_PIXELS, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(Color.MAGENTA) }
        FileOutputStream(File(cache, "bitcoin.img")).use { logo.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        shown(AnalyticsTabs.COINS)
        var waited = 0
        while ("₿" in details() && waited < WAIT_STEPS) {
            Thread.sleep(STEP_MS)
            idleFor(STEP_MS)
            waited++
        }
        assertFalse("the letter gives way to the logo", "₿" in details())
        assertTrue("the row is still there", "BTC" in details())
    }

    private companion object {
        const val LOGO_PIXELS = 64
        const val FULL = 100
        const val STEP_MS = 20L
        const val WAIT_STEPS = 250

        /** Long enough for the bars to grow: 340 ms, after 25 ms more for each bar before. */
        const val BARS_GROWN = 1000L

        /** A frame or two. */
        const val FRAME = 50L

        /** How many of the page's texts are its title and the row of tabs. */
        const val TABS_END = 5

        /** What a tab says that has nothing to show yet. */
        const val EMPTY = "Здесь появятся данные после первой покупки."

        /** More months than there are bars for. */
        const val MANY_MONTHS = 16
        const val PINCH_HINT = "Два пальца на столбцах: разведите — месяцев станет меньше, сведите — больше, " +
            "сдвиньте вбок — другой период."

        /** Under the title of «Где лежит». */
        const val PLACES_NOTE = "Стоимость портфеля по местам хранения: ваши записи, биржи и кошельки, которые " +
            "считаются в этом портфеле. Балансы — на момент последнего чтения: бирж — по ценам самой биржи, " +
            "кошельков — по последним ценам монет."

        /** What the lines of «Где лежит» are said as starting with. */
        val PLACES_SAID = listOf("Ручные записи", "Binance", "OKX", "Стоимость портфеля")

        /** Under a table of more years than it shows side by side. */
        const val EARLIER = "Более ранние годы — слева: сдвиньте таблицу пальцем."

        /** Before an amount a coin without a price may have moved to another month. */
        const val APPROXIMATE = "≈\u00A0"

        /** A year with what is said of it after: «Январь 2026: …», «Итого за 2026: …». */
        val YEAR = Regex(" 20\\d\\d: ")
    }
}
