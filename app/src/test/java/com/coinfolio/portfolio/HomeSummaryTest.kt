package com.coinfolio.portfolio

import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.domain.PerformanceSeries
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import java.time.Duration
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
    private var book = "Основной"
    private val currencies = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val quotes = mapOf("bitcoin" to 68400.0)
    private val snapshot = PortfolioAnalytics.calculate(Portfolio.holdings(buys), quotes, emptyMap())

    private val home = HomeSummary(activity, kit, motion, object : HomeSummary.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            if (failing) throw IllegalArgumentException("broken") else snapshot
        override fun quotes() = quotes
        override fun quoteTime() = 0L
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun uid(): String? = null // nothing is published for the widget
        override fun now() = 1_770_000_000_000L
        override fun priceAt(coin: String, at: Long): Double? = null
        override fun portfolioAllTime(): PerformanceSeries.Frame? = null
        override fun eye() = HeadingEye(EyeLook(hidden, true, 0)) {}
        override fun bookName() = book
        override fun showBooks() { opened += "books" }
        override fun toggleTheme() { opened += "theme" }
        override fun setDisplayCurrency(code: String) { currencies += code }
        override fun openHistory() { opened += "history" }
        override fun openToday() { opened += "today" }
        override fun openInsights() { opened += "insights" }
    })

    @Before fun russian() = I18n.use(false)

    @After fun forgetMarketMoves() { CoinGeckoClient.CHANGE_24H.remove("bitcoin") }

    /**
     * The page leaves the screen and what it left scheduled runs: a Compose page left with a frame pending
     * would hold up Compose in the tests that follow.
     */
    @After fun drain() {
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    private fun panel() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private fun views(v: View, out: MutableList<View> = mutableListOf()): MutableList<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out)
        return out
    }

    private fun texts(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }

    /** The texts [v] shows on screen, from TextViews and Compose alike: Compose draws a note only on screen. */
    private fun shownTexts(v: View): List<String> {
        activity.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        return UiNodes.texts(v).map { it.value }
    }

    private fun described(v: View, prefix: String) =
        views(v).first { it.contentDescription?.toString()?.startsWith(prefix) == true }

    /** The control under [root] on screen described as starting with [start]: a View or a Compose node alike. */
    private fun control(root: View, start: String) = UiNodes.all(root).single { it.description.startsWith(start) }

    @Test fun valueResultAndFigures() {
        val hero = panel()
        val content = panel()
        home.addBalance(hero, content)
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
        val hero = panel()
        home.addBalance(hero, panel())
        assertFalse(shownTexts(hero).any { it.contains("34") })
        control(hero, "Стоимость портфеля скрыта. Открыть историю стоимости")
        hidden = false
        ready = false
        val loading = panel()
        home.addBalance(loading, panel())
        assertTrue(shownTexts(loading).contains("Загрузка…"))
        ready = true
        failing = true
        val broken = panel()
        home.addBalance(broken, panel())
        assertTrue("A ledger that cannot be valued shows no amount", shownTexts(broken).contains("Загрузка…"))
    }

    @Test fun theCurrencySwitchesToTheNextOne() {
        val hero = panel()
        home.addBalance(hero, panel())
        shownTexts(hero) // on screen, where Compose and Views alike can be tapped
        val switch = UiNodes.all(hero).single { it.description.startsWith("Валюта отображения: ") }
        assertEquals("Валюта отображения: ${Formats.currency}. Сменить", switch.description)
        assertTrue("The currency switch handled the tap", switch.click())
        val all = Formats.CURRENCIES.toList()
        assertEquals(listOf(all[(all.indexOf(Formats.currency) + 1) % all.size]), currencies)
    }

    @Test fun brandShowsThePortfolioAndItsSwitch() {
        val hero = panel()
        home.addBrand(hero)
        // On screen, where Compose and Views alike can be read and tapped.
        val shown = shownTexts(hero)
        assertTrue(shown.toString(), shown.contains("Coinfolio"))
        assertTrue(shown.toString(), shown.joinToString("").replace(" ", "") == "CoinfolioОСНОВНОЙ▾")
        val controls = UiNodes.all(hero).map { it.description }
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
        val hero = panel()
        home.addBrand(hero)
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
        val waiting = panel()
        home.addToday(waiting)
        assertTrue(shownTexts(waiting).contains(
            "Ждём вчерашние котировки — сводка появится, как только загрузится история цен."))
        CoinGeckoClient.CHANGE_24H["bitcoin"] = 10.0
        val coin = home.coins(snapshot).single()
        val expected = .5 * (68400.0 - 68400.0 / 1.1)
        assertEquals(expected, coin.changeToday!!, 1e-9)
        assertEquals(10.0, coin.changeTodayPercent!!, 1e-9)
        val content = panel()
        home.addToday(content)
        assertTrue(shownTexts(content).contains(Formats.signedMoney(expected)))
        described(content, "Что произошло сегодня").performClick()
        activity.setContentView(content)
        shadowOf(Looper.getMainLooper()).idle()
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
