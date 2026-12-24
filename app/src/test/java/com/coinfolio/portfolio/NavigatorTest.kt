package com.coinfolio.portfolio

import com.coinfolio.portfolio.ui.nav.PageRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the user is, where back leads, and whether a render draws the same page again. */
class NavigatorTest {
    private val nav = Navigator()

    @Test fun theAppStartsOnTheHomeTabWithNowhereToGoBack() {
        assertTrue(nav.home())
        assertTrue(nav.mainTab())
        assertFalse(nav.canGoBack())
        assertFalse(nav.roomy())
    }

    /** The statistics of use are told the kind of page, never which coin. */
    @Test fun theScreenNameIsTheSectionOrTheKindOfCoinPage() {
        assertEquals("portfolio", nav.screenName())
        nav.open("settings")
        assertEquals("settings", nav.screenName())
        nav.openCoin("bitcoin")
        assertEquals("coin", nav.screenName())
        nav.assetHistoryCoin = "bitcoin"
        assertEquals("coin_history", nav.screenName())
        nav.back()
        assertEquals("coin", nav.screenName())
    }

    /** The page of an exchange: which exchange it is, back leaves it for the home page, and its kind alone is told. */
    @Test fun thePageOfAnExchangeIsUnderThePortfolio() {
        assertNull(nav.exchange())
        nav.open("exchanges")
        assertNull("«Биржи» is not the page of an exchange", nav.exchange())
        for (exchange in listOf("binance", "okx", "bybit", "coinbase", "kraken")) {
            nav.open(PageRoute.exchange(exchange))
            assertEquals(exchange, nav.exchange())
            assertEquals("exchange/$exchange", nav.route())
            assertEquals("Never which exchange", "exchange", nav.screenName())
            assertTrue(nav.canGoBack())
            nav.back()
            assertEquals("portfolio", nav.route())
            assertNull(nav.exchange())
        }
    }

    @Test fun aTabTapOpensAnotherTabButNotTheSameOneOrAPage() {
        assertFalse("Already on display", nav.tab("portfolio"))
        assertFalse("Not a bottom tab", nav.tab("history"))
        assertTrue(nav.tab("analytics"))
        assertTrue(nav.showing("analytics"))
        assertTrue(nav.roomy())
        nav.openCoin("bitcoin")
        assertTrue("A coin page over the tab: the same tab opens it again", nav.tab("portfolio"))
        assertNull(nav.selectedCoinId)
    }

    @Test fun backGoesFromACoinHistoryToItsPageAndThenHome() {
        assertTrue(nav.openCoin("bitcoin"))
        assertFalse("The same coin again", nav.openCoin("bitcoin"))
        nav.selectedCoinId = null
        nav.assetHistoryCoin = "bitcoin"
        assertTrue(nav.underPortfolio())
        assertTrue(nav.roomy())
        assertTrue(nav.canGoBack())
        nav.back()
        assertTrue(nav.backwardMotion)
        assertEquals("bitcoin", nav.selectedCoinId)
        assertNull(nav.assetHistoryCoin)
        nav.back()
        assertTrue(nav.home())
        assertFalse(nav.canGoBack())
    }

    @Test fun theNavigationGraphHasAPageUnderEveryPageBackLeavesForAnother() {
        // Back in the app and the graph's back stack agree: there is a page under one exactly where back goes on.
        fun check(where: String) =
            assertEquals(where, nav.canGoBack(), PageRoute.stack(nav.route()).size > 1)
        check("home")
        for (section in PageRoute.SECTIONS) {
            nav.open(section)
            check(section)
        }
        nav.openCoin("bitcoin")
        check("a coin's page")
        nav.selectedCoinId = null
        nav.assetHistoryCoin = "bitcoin"
        check("a coin's history")
        nav.back()
        assertEquals(PageRoute.stack("coin/bitcoin/history").dropLast(1), PageRoute.stack(nav.route()))
        nav.back()
        assertEquals(PageRoute.stack("coin/bitcoin").dropLast(1), PageRoute.stack(nav.route()))
    }

    @Test fun pagesUnderThePortfolioKeepItsTabLit() {
        for (page in listOf("history", "today", "insights", "exchanges", "other", "exchange/binance", "exchange/okx")) {
            nav.open(page)
            assertTrue(page, nav.underPortfolio())
            assertFalse(page, nav.mainTab())
            assertTrue(page, nav.roomy())
            assertEquals(page, page != "history", nav.subpage())
        }
        nav.open("settings")
        assertFalse(nav.underPortfolio())
        assertFalse(nav.roomy())
    }

    @Test fun eachPageIsNamedByItsRoute() {
        assertEquals("portfolio", nav.route())
        nav.open("today")
        assertEquals("today", nav.route())
        nav.openCoin("bitcoin")
        assertEquals("coin/bitcoin", nav.route())
        nav.selectedCoinId = null
        nav.assetHistoryCoin = "bitcoin"
        assertEquals("coin/bitcoin/history", nav.route())
        nav.rendered()
        assertEquals("coin/bitcoin/history", nav.lastRenderedRoute)
        assertTrue(nav.samePage())
        assertNull("A coin's history is not a tab", nav.renderedTab())
        nav.back()
        assertEquals("coin/bitcoin", nav.route())
        assertFalse(nav.samePage())
    }

    @Test fun aRenderRemembersThePageAndItsTab() {
        assertFalse("Nothing was drawn yet", nav.samePage())
        assertNull(nav.renderedTab())
        nav.rendered()
        assertTrue(nav.samePage())
        assertEquals("portfolio", nav.lastRenderedRoute)
        assertEquals("portfolio", nav.renderedTab())
        nav.openCoin("ethereum")
        assertFalse(nav.samePage())
        nav.rendered()
        assertNull("A coin page is not a tab", nav.renderedTab())
    }
}
