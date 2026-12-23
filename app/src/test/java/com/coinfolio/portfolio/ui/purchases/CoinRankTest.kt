package com.coinfolio.portfolio.ui.purchases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How well the words typed in «Выберите монету» find a coin ([coinRank]): the lower, the better found. */
class CoinRankTest {
    private fun rank(name: String, symbol: String, id: String, term: String) = coinRank(name, symbol, id, term)

    @Test fun aCoinIsFoundBestByItsWholeNameTickerOrId() {
        assertEquals(0, rank("Bitcoin", "BTC", "bitcoin", "btc"))
        assertEquals(0, rank("Bitcoin", "BTC", "bitcoin", "bitcoin"))
        assertEquals(0, rank("Toncoin", "TON", "the-open-network", "the-open-network"))
        assertEquals(0, rank("USD Coin", "USDC", "usd-coin", "usd coin"))
    }

    @Test fun thenByTheStartOfItsTickerThenOfAWordOfItsNameThenOfItsId() {
        assertEquals(1, rank("TRON", "TRX", "tron", "tr"))
        assertEquals(1, rank("Tether", "USDT", "tether", "usd"))
        assertEquals(2, rank("Tether", "USDT", "tether", "te"))
        assertEquals(2, rank("Shiba Inu", "SHIB", "shiba-inu", "inu"))
        assertEquals(2, rank("NEAR Protocol", "NEAR", "near", "proto"))
        assertEquals(3, rank("Toncoin", "TON", "the-open-network", "the"))
        assertEquals(3, rank("Avalanche", "AVAX", "avalanche-2", "avalanche-"))
    }

    @Test fun lastByWhatIsOnlyInsideAndNotAtAllByWhatIsInNone() {
        assertEquals(4, rank("Bitcoin", "BTC", "bitcoin", "coin"))
        assertEquals(4, rank("Tether", "USDT", "tether", "sdt"))
        assertEquals(4, rank("Toncoin", "TON", "the-open-network", "open"))
        assertNull(rank("Bitcoin", "BTC", "bitcoin", "eth"))
        assertNull(rank("Bitcoin", "BTC", "bitcoin", "pepe"))
    }

    @Test fun oneOrTwoLettersFindOnlyWhatStartsWithThem() {
        assertNull(rank("Bitcoin", "BTC", "bitcoin", "t"))
        assertNull(rank("Ethereum", "ETH", "ethereum", "th"))
        assertEquals(1, rank("Ethereum", "ETH", "ethereum", "et"))
        assertEquals(2, rank("Bitcoin", "BTC", "bitcoin", "bi"))
        assertEquals(0, rank("Sui", "SUI", "sui", "sui"))
    }

    @Test fun theCaseOfACoinsLettersDoesNotMatter() {
        assertEquals(0, rank("XRP", "XRP", "ripple", "xrp"))
        assertEquals(2, rank("Моя Монета", "MY", "my-coin", "мон"))
        assertTrue(rank("BNB", "BNB", "binancecoin", "bin")!! > rank("BNB", "BNB", "binancecoin", "bnb")!!)
    }
}
