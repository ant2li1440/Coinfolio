package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.domain.AssetList
import com.coinfolio.portfolio.domain.ExchangeBalance
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.portfolio.HomeTop
import java.time.Duration
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The top of the home page: value, result, the three figures, the currency switch and «Сегодня». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeSummaryTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private var hidden = false
    private var ready = true
    private var failing = false
    private var atTodaysRate = 0
    private var balances = emptyList<ExchangeBalance>()
    private var walletsPlace: WalletPlace? = null
    private var book = "Основной"
    private var uid: String? = null // nothing is published for the widget unless a test signs in
    private val currencies = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val quotes = mapOf("bitcoin" to 68400.0)
    private var snapshot = PortfolioAnalytics.calculate(Portfolio.holdings(buys), quotes, emptyMap())

    private val home = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            if (failing) throw IllegalArgumentException("broken") else snapshot
        override fun assets(): AssetList = AssetList.of(snapshot(), balances, { null }, emptyMap())
        override fun walletsPlace(): WalletPlace? = walletsPlace
        override fun atTodaysRate() = atTodaysRate
        override fun quotes() = quotes
        override fun quoteTime() = 0L
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun uid(): String? = uid
        override fun now() = 1_770_000_000_000L
        override fun priceAt(coin: String, at: Long): Double? = null
        override fun portfolioAllTime(): PerformanceSeries.Frame? = null
        override fun eye() = HeadingEye(EyeLook(hidden, true, 0)) {}
        override fun bookName() = book
        override fun showBooks() { opened += "books" }
        override fun toggleTheme() { opened += "theme" }
        override fun chooseDisplayCurrency() { currencies += "list" }
        override fun openHistory() { opened += "history" }
        override fun openToday() { opened += "today" }
        override fun openInsights() { opened += "insights" }
    })

    @Before fun russian() = AppLanguage.use(false)

    @After fun backInRussian() = AppLanguage.use(false)

    @After fun forgetMarketMoves() { CoinGeckoClient.CHANGE_24H.remove("bitcoin") }

    /**
     * The page leaves the screen and what it left scheduled runs: a Compose page left with a frame pending
     * would hold up Compose in the tests that follow.
     */
    @After fun drain() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    /**
     * The top of the home page, each drawn as the page draws it: the brand with the value and its result, then the
     * three figures.
     */
    private fun top(): Pair<View, View> {
        val parts = partsOf { home.addTop(it, Rect(), null) }
        return partsView(activity, parts.take(1)) to partsView(activity, parts.drop(1))
    }

    /** «Что произошло сегодня» and the button to «Анализ портфеля», drawn as the page draws them. */
    private fun today(): View = partsView(activity, partsOf { home.addToday(it, true) })

    /** The texts [v] shows on screen, from TextViews and Compose alike: Compose draws a note only on screen. */
    private fun shownTexts(v: View): List<String> {
        activity.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        return UiNodes.texts(v).map { it.value }
    }

    /** The control under [root] on screen described as starting with [start]: a View or a Compose node alike. */
    private fun control(root: View, start: String) = UiNodes.all(root).single { it.description.startsWith(start) }

    /** What the page keeps for the widget and the daily summary, or null before it kept anything. */
    private fun kept(): String? =
        activity.getSharedPreferences("coinfolio_summary_v1", Context.MODE_PRIVATE).getString("snapshot", null)

    /**
     * What the exchanges and the wallets hold is kept as one sum, and beside it the wallets' part, with the portfolio
     * they are counted in: only that part is read again in the background.
     */
    @Test fun theSummaryKeepsTheWalletsPartOfWhatIsHeld() {
        uid = "u1"
        balances = listOf(
            ExchangeBalance("okx", "SOL", 2.0, 100.0),
            ExchangeBalance("wallet/1", "SOL", 3.0, 100.0, coin = "solana"),
            ExchangeBalance("wallet/2", "XRP", 50.0, 2.0, coin = "ripple"),
            ExchangeBalance("wallet/2", "ODD", 1.0, null),
        )
        walletsPlace = WalletPlace("trips")
        today()
        val kept = JSONObject(kept()!!)
        assertEquals(600.0, kept.getDouble("exchanges"), 1e-9)
        assertEquals(400.0, kept.getDouble("wallets"), 1e-9)
        assertEquals("trips", kept.getString("walletsBook"))

        walletsPlace = null
        today()
        assertFalse(kept()!!, kept()!!.contains("wallets"))
    }

    /**
     * The widget and the daily summary keep the last figures the page counted in full: figures with a coin held
     * without a price leave what was kept as it was.
     */
    @Test fun theSummaryKeepsOnlyFiguresCountedInFull() {
        uid = "u1"
        today()
        val full = kept()
        assertTrue(full.toString(), full!!.contains("bitcoin"))
        val ethereum = Portfolio.Purchase("p2", "ethereum", 1.0, 3000.0, "2025-10-02", 3000.0)
        snapshot = PortfolioAnalytics.calculate(Portfolio.holdings(buys + ethereum), quotes, emptyMap())
        assertFalse(snapshot.complete)
        today()
        assertEquals(full, kept())
    }

    @Test fun valueResultAndFigures() {
        val (hero, content) = top()
        val figures = shownTexts(content)
        assertTrue(figures.toString(), figures.contains(Formats.money(30000.0)))
        assertTrue(figures.contains(Formats.signedMoney(4200.0)))
        assertTrue(figures.contains(Formats.signedPercent(14.0)))
        val top = shownTexts(hero)
        assertTrue(top.toString(), top.contains(Formats.money(34200.0)))
        assertTrue(top.contains("↗ " + Formats.signedPercent(14.0)))
        assertTrue(top.contains(Formats.signedMoney(4200.0) + " за всё время"))
        val value = control(hero, Formats.money(34200.0))
        assertEquals(Formats.money(34200.0) + ". Открыть историю стоимости", value.description)
        assertTrue("The value handled the tap", value.click())
        assertEquals(listOf("history"), opened)
    }

    @Test fun hiddenLoadingAndBrokenFigures() {
        hidden = true
        val hero = top().first
        assertFalse(shownTexts(hero).any { it.contains("34") })
        control(hero, "Стоимость портфеля скрыта. Открыть историю стоимости")
        hidden = false
        ready = false
        val loading = top().first
        assertTrue(shownTexts(loading).contains("Загрузка…"))
        ready = true
        failing = true
        val broken = top().first
        assertTrue("A ledger that cannot be valued shows no amount", shownTexts(broken).contains("Загрузка…"))
    }

    /** Under the figures, a note says how many records took today's rate; there is none without figures. */
    @Test fun theNoteCountsTheRecordsAtTodaysRateUnderTheFigures() {
        fun notes() = shownTexts(top().second).filter { it.contains("по сегодняшнему курсу") }
        assertEquals(emptyList<String>(), notes())
        atTodaysRate = 2
        val note = "Записей по сегодняшнему курсу ${Formats.currency}: 2 — курс на их день неизвестен."
        assertEquals(listOf(note), notes())
        ready = false
        assertEquals("no note while the ledger loads", emptyList<String>(), notes())
        ready = true
        failing = true
        assertEquals("no note under a ledger that cannot be valued", emptyList<String>(), notes())
    }

    /** In English the top says in English the name, the value, its result and the figures. */
    @Test fun inEnglishTheTopIsSaidInEnglish() {
        AppLanguage.use(true)
        val (hero, content) = top()
        val shown = shownTexts(hero)
        assertTrue(shown.toString(), shown.contains(Formats.signedMoney(4200.0) + " all time"))
        assertEquals(Formats.money(34200.0) + ". Open value history", control(hero, Formats.money(34200.0)).description)
        val brand = control(hero, "Portfolio: ").description
        assertTrue(brand, brand.endsWith(". Change"))
        val labels = listOf("INVESTED", "RESULT", "RETURN") // in capitals, as an overline shows them
        assertEquals(labels, shownTexts(content).filter { it in labels })
        hidden = true
        val hiddenTop = top().first
        shownTexts(hiddenTop)
        control(hiddenTop, "Portfolio value hidden. Open value history")
        hidden = false
        ready = false
        assertTrue(shownTexts(top().first).contains("Loading…"))
    }

    /** «USD ▾» opens the list of the display currencies (DisplayCurrenciesTest reads the list itself). */
    @Test fun theCurrencySwitchOpensTheListOfCurrencies() {
        val hero = top().first
        shownTexts(hero) // on screen, where Compose and Views alike can be tapped
        val switch = UiNodes.all(hero).single { it.description.startsWith("Валюта отображения: ") }
        assertEquals("Валюта отображения: ${Formats.currency}. Сменить", switch.description)
        assertTrue("The currency switch handled the tap", switch.click())
        assertEquals(listOf("list"), currencies)
    }

    @Test fun brandShowsThePortfolioAndItsSwitch() {
        val hero = top().first
        // On screen, where Compose and Views alike can be read and tapped; the row is over the value.
        val all = shownTexts(hero)
        val row = UiNodes.tagged(hero, HomeTop.BRAND_TAG).single()
        val shown = UiNodes.texts(hero).filter { row.contains(it.bounds) }.map { it.value }
        assertTrue(all.toString(), shown.contains("Coinfolio"))
        assertTrue(shown.toString(), shown.joinToString("").replace(" ", "") == "CoinfolioОСНОВНОЙ▾")
        val controls = UiNodes.all(hero).filter { row.contains(it.bounds) }.map { it.description }
        assertEquals(listOf("Портфель: Основной. Сменить", "Включить тёмную тему"), controls)
        assertTrue("The portfolio's name handled the tap", UiNodes.find(hero, controls[0])!!.click())
        assertTrue("The theme switch handled the tap", UiNodes.find(hero, controls[1])!!.click())
        assertEquals(listOf("books", "theme"), opened)
    }

    // Real text measuring: without it every letter is a pixel wide.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aLongPortfolioNameGivesWayToTheBrandAndTheThemeSwitch() {
        book = "Долгосрочные накопления на пенсию"
        val hero = top().first
        // A narrow phone's column.
        val width = (NARROW_DP * activity.resources.displayMetrics.density).toInt()
        activity.setContentView(FrameLayout(activity).apply { addView(hero, FrameLayout.LayoutParams(width, -2)) })
        shadowOf(Looper.getMainLooper()).idle()
        val row = Rect().also { hero.getGlobalVisibleRect(it) }
        val brand = UiNodes.texts(hero).first { it.value == "Coinfolio" }.bounds
        assertTrue("«Coinfolio» stays on one line: $brand", brand.width() > brand.height())
        val name = UiNodes.find(hero, "Портфель: Долгосрочные накопления на пенсию. Сменить")!!.bounds
        val switch = UiNodes.find(hero, "Включить тёмную тему")!!.bounds
        assertTrue("The name follows «Coinfolio»: $brand, $name", name.left >= brand.right)
        assertTrue("The theme switch follows the name: $name, $switch", switch.left >= name.right)
        assertTrue("The theme switch is in the row: $switch, $row", switch.right <= row.right)
        val label = UiNodes.texts(hero).first { it.value.startsWith("ДОЛГОСРОЧНЫЕ") }.bounds
        assertTrue("The name is on one line: $label", label.height() < brand.height())
    }

    @Test fun todayWaitsForYesterdayThenShowsTheMove() {
        val waiting = today()
        assertTrue(shownTexts(waiting).contains(
            "Ждём вчерашние котировки — сводка появится, как только загрузится история цен."))
        CoinGeckoClient.CHANGE_24H["bitcoin"] = 10.0
        val coin = home.coins(snapshot).single()
        val expected = .5 * (68400.0 - 68400.0 / 1.1)
        assertEquals(expected, coin.changeToday!!, 1e-9)
        assertEquals(10.0, coin.changeTodayPercent!!, 1e-9)
        val content = today()
        assertTrue(shownTexts(content).contains(Formats.signedMoney(expected)))
        activity.setContentView(content)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("The card handled the tap", control(content, "Что произошло сегодня").click())
        val analysis = UiNodes.all(content).first { it.description.startsWith("Анализ портфеля") }
        assertTrue("«Анализ портфеля» handled the tap", analysis.click())
        assertEquals(listOf("today", "insights"), opened)
        assertNull("No chart yet: no time-weighted return", home.facts(snapshot).portfolioReturn)
    }

    private companion object {
        /** The column of a 320dp phone. */
        const val NARROW_DP = 288
    }
}
