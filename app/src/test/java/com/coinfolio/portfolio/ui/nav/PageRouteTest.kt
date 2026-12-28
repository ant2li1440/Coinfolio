package com.coinfolio.portfolio.ui.nav

import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.wallets.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every page of the app is named by one route, and a route names one page or none. */
class PageRouteTest {
    @Test fun aSectionIsItsOwnRoute() {
        for (section in PageRoute.SECTIONS) {
            assertEquals(section, PageRoute.of(section, null, null))
            assertEquals(PageRoute(section), PageRoute.parse(section))
        }
    }

    /** The page of each exchange is a section of its own, named after the exchange; no other section is one. */
    @Test fun eachExchangeHasAPageOfItsOwn() {
        for (exchange in Exchanges.ALL) {
            val section = PageRoute.exchange(exchange)
            assertEquals("exchange/$exchange", section)
            assertTrue(section, section in PageRoute.SECTIONS)
            assertEquals(exchange, PageRoute.exchangeOf(section))
            assertEquals(listOf("portfolio", section), PageRoute.stack(section))
        }
        val others = listOf(null, "", "exchanges", "portfolio", "exchange/", "exchange/kucoin", "exchange/Binance")
        for (section in others) assertNull(section, PageRoute.exchangeOf(section))
        assertNull("An exchange the app does not know has no page", PageRoute.parse("exchange/kucoin"))
        assertEquals(listOf("portfolio"), PageRoute.stack("exchange/kucoin"))
    }

    /** Each kind of wallet has a page that connects one, and each connected wallet, a number in the book, its own. */
    @Test fun walletsHavePagesToConnectOneAndOneForEachConnected() {
        for (wallet in Wallet.entries) {
            val section = PageRoute.connect(wallet)
            assertEquals("connect/${wallet.id}", section)
            assertTrue(section, section in PageRoute.SECTIONS)
            assertEquals(wallet, PageRoute.connectOf(section))
            assertEquals(listOf("portfolio", section), PageRoute.stack(section))
        }
        for (section in listOf(null, "", "portfolio", "connect/", "connect/kucoin", "connect/MetaMask")) {
            assertNull(section, PageRoute.connectOf(section))
        }
        val page = PageRoute.wallet("12")
        assertEquals("wallet/12", page)
        assertEquals("12", PageRoute.walletOf(page))
        assertEquals(PageRoute(page), PageRoute.parse(page))
        assertEquals(page, PageRoute.of(page, null, null))
        assertEquals(listOf("portfolio", page), PageRoute.stack(page))
        assertNull(PageRoute.walletOf("portfolio"))
        for (section in listOf(null, "", "wallet/", "wallet/a", "wallet/1/2", "wallet/-1", PageRoute.WALLET)) {
            assertNull(section, PageRoute.walletOf(section))
            assertNull(section, PageRoute.parse(section))
        }
    }

    @Test fun aCoinsPageAndItsHistoryAreUnderThePortfolio() {
        assertEquals("coin/bitcoin", PageRoute.of("portfolio", "bitcoin", null))
        assertEquals("coin/bitcoin/history", PageRoute.of("portfolio", null, "bitcoin"))
        assertEquals("A coin's history is drawn over its page", "coin/bitcoin/history",
            PageRoute.of("portfolio", "ethereum", "bitcoin"))
        assertEquals(PageRoute("portfolio", coin = "bitcoin"), PageRoute.parse("coin/bitcoin"))
        assertEquals(PageRoute("portfolio", historyCoin = "bitcoin"), PageRoute.parse("coin/bitcoin/history"))
    }

    @Test fun everyPageComesBackFromItsRoute() {
        val pages = PageRoute.SECTIONS.map { PageRoute(it) } + listOf(
            PageRoute("portfolio", coin = "usd-coin"),
            PageRoute("portfolio", coin = "history"),
            PageRoute("portfolio", historyCoin = "wrapped.eth_2"),
            PageRoute("portfolio", historyCoin = "history"),
        )
        for (page in pages) assertEquals(page.route, page, PageRoute.parse(page.route))
    }

    @Test fun backGoesThroughThePagesUnderARoute() {
        assertEquals(listOf("portfolio"), PageRoute.stack("portfolio"))
        for (section in PageRoute.SECTIONS - "portfolio") {
            assertEquals(section, listOf("portfolio", section), PageRoute.stack(section))
        }
        assertEquals(listOf("portfolio", "coin/bitcoin"), PageRoute.stack("coin/bitcoin"))
        assertEquals(
            listOf("portfolio", "coin/bitcoin", "coin/bitcoin/history"),
            PageRoute.stack("coin/bitcoin/history"),
        )
        assertEquals("The sign-in page is alone", listOf("signin"), PageRoute.stack(PageRoute.SIGN_IN))
        for (route in listOf("", "add", "coin/Bitcoin", PageRoute.COIN)) {
            assertEquals("Drawn where the home page is: $route", listOf("portfolio"), PageRoute.stack(route))
        }
    }

    @Test fun aRouteThatNamesNoPageIsNotParsed() {
        for (route in listOf(null, "", "Portfolio", "add", "coin/", "coin//history", "coin/Bitcoin", "coin/a/b",
            "coin/bitcoin/history/x", "coins/bitcoin", PageRoute.COIN, PageRoute.COIN_HISTORY)) {
            assertNull(route, PageRoute.parse(route))
        }
    }
}
