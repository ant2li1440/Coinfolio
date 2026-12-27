package com.coinfolio.portfolio.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Whose logo a ticker gets when the app does not know which coin it is: read from an answer CoinGecko gave on
 * 2026-12-26 to `/coins/markets?symbols=solo,ethw,newt,btc,zzzznotacoin&include_tokens=all` (the fields the app
 * reads, kept in coingecko/markets-symbols-all.json). Four coins share SOLO and eleven share BTC there. No network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TickerLogosTest {
    private val answer = checkNotNull(javaClass.classLoader).getResource("coingecko/markets-symbols-all.json")!!
        .readText()
    private val coins = TickerLogos.byTicker(TickerLogos.parse(answer))

    private fun logo(ticker: String, price: Double?) = TickerLogos.choose(price, coins[ticker].orEmpty())

    private fun image(id: String) = TickerLogos.parse(answer).single { it.id == id }.image!!

    @Test fun theAnswerIsReadCoinByCoinUnderTickersInUpperCase() {
        assertEquals(setOf("BTC", "ETHW", "NEWT", "SOLO"), coins.keys)
        assertEquals(
            listOf("solomon", "solo-coin", "solordi", "solomon-defina"),
            coins.getValue("SOLO").map { it.id },
        )
        val sologenic = coins.getValue("SOLO").single { it.id == "solo-coin" }
        assertEquals(0.0051653, sologenic.price!!, 0.0)
        assertEquals(2894, sologenic.rank)
        assertEquals(11, coins.getValue("BTC").size)
        val unranked = coins.getValue("BTC").single { it.id == "alpen-bridged-bitcoin-alpen" }
        assertNull(unranked.rank)
        assertNull(unranked.price)
    }

    /** SOLO is four coins: the price the exchange gives says which one is held. */
    @Test fun ofCoinsThatShareATickerThePriceSaysWhich() {
        assertEquals(image("solo-coin"), logo("SOLO", 0.0052))
        assertEquals(image("solomon"), logo("SOLO", 0.41))
        assertEquals(image("solordi"), logo("SOLO", 0.00002))
    }

    /** A quarter either way is the same coin; further off it is another asset, and it gets no logo. */
    @Test fun aPriceFarFromEveryCoinGivesNoLogo() {
        val newt = coins.getValue("NEWT").single().price!!
        assertEquals(image("newton-protocol"), logo("NEWT", newt * 1.24))
        assertEquals(image("newton-protocol"), logo("NEWT", newt / 1.24))
        assertNull(logo("NEWT", newt * 1.26))
        assertNull(logo("NEWT", newt / 1.26))
        assertNull(logo("SOLO", 0.05))
    }

    /** Bitcoin and its wrapped copies cost the same: the one highest by market value is Bitcoin itself. */
    @Test fun ofCoinsAtOnePriceTheHighestByMarketValueIsTaken() {
        assertEquals(image("bitcoin"), logo("BTC", 49_000.0))
        assertEquals(image("bitcoin"), logo("BTC", 47_500.0))
    }

    /** Of coins without a rank at one price, the nearest in price. */
    @Test fun ofUnrankedCoinsAtOnePriceTheNearestIsTaken() {
        val near = SymbolCoin("x", "near", 1.02, null, "https://assets.coingecko.com/a.png")
        val far = SymbolCoin("x", "far", 1.2, null, "https://assets.coingecko.com/b.png")
        assertEquals(near.image, TickerLogos.choose(1.0, listOf(far, near)))
        assertEquals(far.image, TickerLogos.choose(1.19, listOf(far, near)))
    }

    /** An asset its exchange does not price: the coin when it is the only one under the ticker, else no guess. */
    @Test fun withoutAPriceOnlyATickerOfOneCoinGetsItsLogo() {
        assertEquals(image("ethereum-pow-iou"), logo("ETHW", null))
        assertNull(logo("SOLO", null))
        assertNull(logo("BTC", null))
        assertNull(logo("ZZZZNOTACOIN", null))
        assertNull(logo("ZZZZNOTACOIN", 1.0))
        for (none in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals("a price of $none is no price", image("ethereum-pow-iou"), logo("ETHW", none))
            assertNull("a price of $none is no price", logo("SOLO", none))
        }
    }

    @Test fun aCoinWithoutALogoGivesNone() {
        val bare = SymbolCoin("x", "bare", 1.0, 5, null)
        assertNull(TickerLogos.choose(1.0, listOf(bare)))
        assertNull(TickerLogos.choose(null, listOf(bare)))
    }

    /** Only CoinGecko's own picture hosts are loaded from; rows without a symbol or an id are left out. */
    @Test fun whatIsNotACoinOrNotCoinGeckosPictureIsLeftOut() {
        val read = TickerLogos.parse(
            """[{"id":"a","symbol":"aa","image":"https://evil.example/a.png","current_price":2,"market_cap_rank":7},
                {"id":"b","symbol":"aa","image":"http://assets.coingecko.com/b.png","current_price":-1},
                {"id":"c","symbol":"aa","image":7,"current_price":"3","market_cap_rank":0},
                {"id":"","symbol":"aa"}, {"symbol":"aa"}, {"id":"d"}, {"id":"e","symbol":" "}, 5, null]""",
        )
        assertEquals(listOf("a", "b", "c"), read.map { it.id })
        assertTrue(read.all { it.image == null })
        assertEquals(listOf(2.0, null, null), read.map { it.price })
        assertEquals(listOf(7, null, null), read.map { it.rank })
    }

    @Test fun anAnswerThatIsNoListIsAnError() {
        assertThrows(IOException::class.java) { TickerLogos.parse("""{"status":{"error_code":429}}""") }
        assertThrows(IOException::class.java) { TickerLogos.parse("Throttled") }
        assertEquals(emptyList<SymbolCoin>(), TickerLogos.parse("[]"))
    }

    @Test fun onlyTickersOfLatinLettersAndDigitsAreAskedAbout() {
        for (ticker in listOf("BTC", "1INCH", "A", "ABCDEFGHIJ0123456789")) {
            assertTrue(ticker, TickerLogos.askable(ticker))
        }
        for (ticker in listOf("", "btc", "BT C", "BTC,ETH", "BTC&x=1", "ЯБЛ", "ABCDEFGHIJ01234567890")) {
            assertFalse(ticker, TickerLogos.askable(ticker))
        }
    }
}
