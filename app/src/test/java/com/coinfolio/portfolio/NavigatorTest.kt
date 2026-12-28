package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.wallets.Wallet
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

    /** A coin opened from the page of an exchange is over that page: Back returns there, and then goes home. */
    @Test fun backFromACoinOpenedOnAnExchangesPageReturnsToThatPage() {
        nav.open("exchange/binance")
        assertTrue(nav.openCoin("ethereum"))
        assertEquals("coin/ethereum", nav.route())
        assertNull("The coin's page is under the portfolio", nav.exchange())
        assertTrue(nav.overExchange())
        assertTrue(nav.canGoBack())

        nav.back()

        assertTrue(nav.backwardMotion)
        assertEquals("exchange/binance", nav.route())
        assertEquals("binance", nav.exchange())
        nav.back()
        assertTrue(nav.home())
    }

    /** Only that coin, opened from there: the same coin opened later from the home page goes back home. */
    @Test fun aCoinOpenedFromAnywhereElseGoesBackHome() {
        nav.open("exchange/okx")
        nav.openCoin("ethereum")
        nav.back()
        nav.back()
        nav.openCoin("ethereum")
        assertFalse(nav.overExchange())
        nav.back()
        assertTrue("Opened from the home page", nav.home())

        nav.open("exchange/okx")
        nav.openCoin("ethereum")
        nav.open("analytics")
        // However the coin is put on display after another page was opened, as a screen restored puts it.
        nav.selectedCoinId = "ethereum"
        assertFalse("The exchange's page is forgotten with the page opened since", nav.overExchange())
        nav.back()
        assertTrue(nav.home())
    }

    /** From «Биржи и кошельки» to the page that connects a wallet, to its own page: Back goes the same way. */
    @Test fun backFromAWalletsPageGoesWhereItWasOpenedFrom() {
        nav.open("exchanges")
        nav.openOver("connect/ledger")
        assertEquals(Wallet.LEDGER, nav.connecting())
        assertEquals("Never which wallet", "connect_wallet", nav.screenName())
        nav.openOver("connect/ledger")
        nav.replace("wallet/3")
        assertEquals("3", nav.wallet())
        assertNull(nav.connecting())
        assertEquals("wallet", nav.screenName())
        assertEquals("wallet/3", nav.route())
        assertTrue(nav.openCoin("bitcoin"))
        assertNull(nav.wallet())
        assertFalse("A wallet is not an exchange", nav.overExchange())
        nav.back()
        assertEquals("wallet/3", nav.route())
        nav.back()
        assertEquals("exchanges", nav.route())
        nav.back()
        assertTrue(nav.home())
        assertFalse(nav.canGoBack())
    }

    @Test fun aWalletsPageOpenedFromTheHomePageGoesBackHome() {
        nav.openOver("wallet/1")
        nav.back()
        assertTrue(nav.home())

        nav.open("exchanges")
        nav.openOver("wallet/1")
        nav.open("analytics")
        nav.back()
        assertTrue("What was under is forgotten with the page opened since", nav.home())
    }

    /** The unlocks of a coin opened from the coin's page, itself opened from an exchange's: Back goes the same way. */
    @Test fun backFromACoinsUnlocksLeadsToTheCoin() {
        nav.open("exchange/binance")
        nav.openCoin("arbitrum")
        nav.openOver("unlock")
        assertEquals("unlock", nav.route())
        assertEquals("Never which coin", "unlock", nav.screenName())
        assertEquals(listOf("exchange/binance", "coin/arbitrum"), nav.under())
        assertTrue(nav.underPortfolio())
        val again = Navigator()
        again.restore("unlock", nav.under())
        for (page in listOf(nav, again)) {
            page.back()
            assertEquals("coin/arbitrum", page.route())
            page.back()
            assertEquals("exchange/binance", page.route())
        }

        nav.open("unlocks")
        nav.rendered()
        nav.openOver("unlock")
        nav.rendered()
        assertFalse(nav.returns())
        nav.back()
        assertEquals("unlocks", nav.route())
        assertTrue("The calendar is where it was left", nav.returns())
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
        // A coin opened from the home page: one opened from the page of an exchange goes back there (below).
        nav.open("portfolio")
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
        for (page in listOf("history", "today", "insights", "exchanges", "other", "exchange/binance", "exchange/okx",
            "connect/metamask", "wallet/1", "sections")) {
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

    @Test fun theSecurityPageIsUnderTheSettings() {
        nav.open("settings")
        assertFalse(nav.underSettings())
        nav.openOver("security")
        assertTrue(nav.underSettings())
        assertFalse(nav.underPortfolio())
        assertTrue(nav.subpage())
        assertTrue(nav.roomy())
        nav.back()
        assertEquals("settings", nav.selectedSection)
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
