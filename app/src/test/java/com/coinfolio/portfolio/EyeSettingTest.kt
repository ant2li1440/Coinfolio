package com.coinfolio.portfolio

import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * What the eye hides (settings, «Глаз»): everything, until the user chooses to leave the percents; then every page
 * shows its percents and none of its money or of its numbers of coins. The app itself, with ScreensVisualTest's
 * portfolio and history at fixed prices (HistoryScreen).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EyeSettingTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.waitForIdleIfShown() }

    @Before fun start() = screen.start("light", false)

    @After fun stop() = screen.stop()

    private fun settle() {
        ShadowLooper.idleMainLooper()
        compose.waitForIdleIfShown()
        ShadowLooper.idleMainLooper()
    }

    private fun leavePercents(leave: Boolean) =
        AppContainer.of(screen.fixture.activity).settings.setEyeKeepsPercents(leave)

    /** The texts of [page] with the amounts hidden; [coin] is the coin's whose page it is. */
    private fun hidden(page: HistoryScreen.Page, coin: String? = null): List<String> {
        screen.open(page, coin, mapOf("balancesHidden" to true), false, ::settle)
        return texts()
    }

    private fun page() = screen.fixture.get("pageView") as View

    private fun texts() = UiNodes.texts(page()).map { it.value }

    /** What is said on the page, seen or read out by a screen reader. */
    private fun said() = texts() + UiNodes.all(page()).map { it.description }

    private fun percents(texts: List<String>) = texts.filter { PERCENT.containsMatchIn(it) }

    private fun assertNoMoney() {
        val money = said().filter { MONEY.containsMatchIn(it) }
        assertEquals("No money is said", emptyList<String>(), money)
    }

    @Test fun theEyeHidesEverythingUntilToldToLeaveThePercents() {
        assertEquals("Home", emptyList<String>(), percents(hidden(HistoryScreen.Page.HOME)))
        assertNoMoney()
        assertEquals("A coin", emptyList<String>(), percents(hidden(HistoryScreen.Page.COIN, HistoryScreen.COIN)))
        assertNoMoney()
        screen.tab = AnalyticsTabs.OVERVIEW
        assertEquals("Analytics", emptyList<String>(), percents(hidden(HistoryScreen.Page.ANALYTICS)))
        assertNoMoney()
    }

    /** What [page] says in percents with the amounts shown and the charts of the return, then with them hidden. */
    private fun percentsBothWays(page: HistoryScreen.Page, coin: String?): Pair<List<String>, List<String>> {
        val byReturn = mapOf("portfolioChart" to ChartType.RETURN, "coinChart" to ChartType.RETURN)
        fun said() = texts().flatMap { text -> NUMBER_OF_PERCENTS.findAll(text).map { it.value } }
        screen.open(page, coin, byReturn, false, ::settle)
        val shown = said()
        hidden(page, coin)
        return shown to said()
    }

    /** Whatever a page says in percents while the amounts are shown, it says the same with them hidden. */
    @Test fun noPercentIsLostWithTheAmounts() {
        leavePercents(true)
        val pages = listOf(
            HistoryScreen.Page.HOME to null,
            HistoryScreen.Page.COIN to HistoryScreen.COIN,
            HistoryScreen.Page.HISTORY to null,
            HistoryScreen.Page.HISTORY to HistoryScreen.COIN,
        )
        for ((page, coin) in pages) {
            val (shown, left) = percentsBothWays(page, coin)
            assertTrue("$page has percents", shown.isNotEmpty())
            assertEquals("$page, $coin", shown, left)
            assertNoMoney()
        }
    }

    /** A gain and a loss keep their colours with the percents, and lose them when those are hidden too. */
    @Test fun theColoursStayWithThePercents() {
        val kit = screen.fixture.get("kit") as ViewKit
        screen.fixture.set("balancesHidden", true)
        assertEquals(kit.muted, kit.tone(kit.positive))
        leavePercents(true)
        assertEquals(kit.positive, kit.tone(kit.positive))
        assertEquals(kit.negative, kit.tone(kit.negative))
    }

    /** With the eye open everything is shown, whatever it is set to hide. */
    @Test fun theOpenEyeHidesNothing() {
        for (leave in listOf(false, true)) {
            leavePercents(leave)
            screen.open(HistoryScreen.Page.HOME, null, emptyMap(), false, ::settle)
            assertTrue(percents(texts()).isNotEmpty())
            assertTrue(texts().any { MONEY.containsMatchIn(it) })
        }
    }

    @Test fun thePercentsAreLeftOnTheHomePageAndOnACoins() {
        leavePercents(true)
        val home = hidden(HistoryScreen.Page.HOME)
        assertTrue(home.toString(), percents(home).size > 1)
        assertTrue("The value itself is hidden", DOTS in home)
        assertNoMoney()
        val coin = hidden(HistoryScreen.Page.COIN, HistoryScreen.COIN)
        assertTrue(coin.toString(), percents(coin).isNotEmpty())
        assertTrue("The coins held are hidden", coin.none { it.endsWith(" BTC") && it.first().isDigit() })
        assertNoMoney()
    }

    /** With the percents left the one chart is of the return, in percent: no other is offered. */
    @Test fun theChartLeftIsOfTheReturn() {
        leavePercents(true)
        for (coin in listOf(null, HistoryScreen.COIN)) {
            val texts = hidden(HistoryScreen.Page.HISTORY, coin)
            assertFalse("Not hidden: $texts", CHART_HIDDEN in texts)
            assertFalse("No choice of the chart: $texts", "Стоимость" in texts)
            assertTrue("In percent: $texts", percents(texts).isNotEmpty())
            assertNoMoney()
        }
        screen.fixture.set("balancesHidden", false)
        screen.fixture.invoke("render")
        settle()
        assertTrue("The choice is back with the amounts: ${texts()}", "Стоимость" in texts())
    }

    /** A coin with no records has only its price's chart, which is money. */
    @Test fun aChartOfThePriceAloneIsHidden() {
        leavePercents(true)
        val texts = hidden(HistoryScreen.Page.HISTORY, HistoryScreen.WATCHED)
        assertTrue("$texts", CHART_HIDDEN in texts)
        assertNoMoney()
    }

    @Test fun thePercentsAreLeftInAnalytics() {
        leavePercents(true)
        screen.tab = AnalyticsTabs.OVERVIEW
        val overview = hidden(HistoryScreen.Page.ANALYTICS)
        assertTrue(overview.toString(), percents(overview).size > 1)
        assertNoMoney()
        screen.tab = AnalyticsTabs.COMPOSITION
        val composition = hidden(HistoryScreen.Page.ANALYTICS)
        assertTrue(composition.toString(), percents(composition).size > 1)
        assertNoMoney()
        screen.tab = AnalyticsTabs.COINS
        val coins = hidden(HistoryScreen.Page.ANALYTICS)
        assertTrue(coins.toString(), percents(coins).size > 1)
        assertNull("Only percents are left to measure in", UiNodes.find(page(), "В деньгах"))
        assertNoMoney()
        screen.tab = AnalyticsTabs.DYNAMICS
        val dynamics = hidden(HistoryScreen.Page.ANALYTICS)
        assertTrue(dynamics.toString(), MONTHS_HIDDEN in dynamics)
        assertNoMoney()
    }

    /** What was chosen to be measured in money, and the coin chosen in the ring, say their percents alone. */
    @Test fun whatWasMeasuredInMoneyIsMeasuredInPercents() {
        leavePercents(true)
        val model = ViewModelProvider(screen.fixture.activity)[AnalyticsViewModel::class.java]
        model.extremesInMoney = true
        model.selectedSlice = HistoryScreen.COIN
        model.othersOpen = true
        screen.tab = AnalyticsTabs.OVERVIEW
        val overview = hidden(HistoryScreen.Page.ANALYTICS)
        assertTrue(overview.toString(), "ЛУЧШАЯ · В ПРОЦЕНТАХ" in overview)
        assertNoMoney()
        assertTrue("There is no money to turn to", said().none { "переключить" in it })
        screen.tab = AnalyticsTabs.COMPOSITION
        val composition = hidden(HistoryScreen.Page.ANALYTICS)
        assertTrue(composition.toString(), composition.any { it.endsWith("% · $DOTS") })
        assertNoMoney()
    }

    @Test fun thePercentsAreLeftOnTheDaysPage() {
        leavePercents(true)
        screen.fixture.set("balancesHidden", true)
        screen.fixture.set("selectedSection", "today")
        screen.fixture.invoke("render")
        settle()
        assertTrue(texts().toString(), percents(texts()).isNotEmpty())
        assertNoMoney()
        leavePercents(false)
        screen.fixture.invoke("render")
        settle()
        assertEquals(emptyList<String>(), percents(texts()))
    }

    /** «Глаз» in the settings: what it is set to is under its name, and a choice shows at once. */
    @Test fun theSettingsSayWhatTheEyeHides() {
        screen.fixture.set("selectedSection", "settings")
        screen.fixture.invoke("render")
        settle()
        assertTrue(texts().toString(), texts().containsAll(listOf("Глаз", "Скрывать всё")))
        leavePercents(true)
        screen.fixture.invoke("render")
        settle()
        assertTrue(texts().toString(), "Скрывать только суммы, проценты видны" in texts())
        assertNotNull(UiNodes.all(page()).firstOrNull { it.description.startsWith("Глаз") })
    }

    private companion object {
        /** A percent with its number, and an amount with its currency. */
        val PERCENT = Regex("""\d[\s\u00a0\u202f]?%""")
        val NUMBER_OF_PERCENTS = Regex("""[+−-]?[\d\s\u00a0\u202f.,]*\d[\s\u00a0\u202f]?%""")
        val MONEY = Regex("""\$[\s\u00a0\u202f]?\d""")
        const val DOTS = "••••"
        const val CHART_HIDDEN = "История скрыта"
        const val MONTHS_HIDDEN = "Прибыль по месяцам считается в деньгах: она скрыта вместе с суммами."
    }
}
