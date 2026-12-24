package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tickers of exchanges' files matched to the app's coins; what cannot be matched safely is left to the user. */
class TickersTest {
    private val none = Tickers(emptyList())

    private fun coin(id: String, symbol: String) = Ticker.Known(Leg.Coin(id, symbol))

    @Test fun dollarsAndTheirCoinsAreDollars() {
        for (symbol in listOf("USD", "USDT", "USDC", "FDUSD", "BUSD", "TUSD", "DAI", "USDP", "PYUSD")) {
            assertEquals(symbol, Ticker.Known(Leg.Usd), none.of(symbol))
        }
    }

    /** The user's own USDT is still counted as dollars: no balance of it is kept by an import. */
    @Test fun aStablecoinTheUserKeepsIsStillDollars() {
        val tether = Tickers(listOf(Portfolio.Asset("tether", "USDT", "Tether", "₮")))
        assertEquals(Ticker.Known(Leg.Usd), tether.of("USDT"))
    }

    @Test fun currenciesArePaidInAsThemselves() {
        assertEquals(Ticker.Known(Leg.Money("EUR")), none.of("EUR"))
        assertEquals(Ticker.Known(Leg.Money("RUB")), none.of("rub"))
        assertEquals(Ticker.Known(Leg.Money("TRY")), none.of("TRY"))
    }

    @Test fun checkedCoinsAreFoundByTheirTicker() {
        assertEquals(coin("bitcoin", "BTC"), none.of("BTC"))
        assertEquals(coin("ethereum", "ETH"), none.of(" eth "))
        assertEquals(coin("binancecoin", "BNB"), none.of("BNB"))
        assertEquals(coin("pepe", "PEPE"), none.of("PEPE"))
        // In the app's list of coins, not among Binance's checked ones.
        assertEquals(coin("the-open-network", "TON"), none.of("TON"))
    }

    /** The coin the user keeps under a symbol is the one they mean, before any list's. */
    @Test fun theUsersOwnCoinComesFirst() {
        val own = Tickers(listOf(Portfolio.Asset("uniswap-wormhole", "UNI", "Uniswap (Wormhole)", "U")))
        assertEquals(coin("uniswap-wormhole", "UNI"), own.of("uni"))
    }

    @Test fun twoOwnCoinsUnderOneSymbolAreTheUsersToChooseFrom() {
        val own = Tickers(
            listOf(
                Portfolio.Asset("pepe", "PEPE", "Pepe", "P"),
                Portfolio.Asset("pepe-eth", "pepe", "Pepe on Ethereum", "P"),
                Portfolio.Asset("pepe", "PEPE", "Pepe", "P"),
            ),
        )
        val expected = Ticker.Ambiguous("PEPE", listOf(Leg.Coin("pepe", "PEPE"), Leg.Coin("pepe-eth", "PEPE")))
        assertEquals(expected, own.of("PEPE"))
    }

    /** A symbol nobody checked is not guessed: a token of another chain may have it. */
    @Test fun anUnknownSymbolIsTheUsersToSay() {
        assertEquals(Ticker.Unknown("NEWCOIN"), none.of("newcoin"))
        assertEquals(Ticker.Unknown(""), none.of("  "))
    }

    @Test fun pairsAreSplitAtTheirSeparator() {
        assertEquals("BTC" to "USDT", Tickers.split("BTC-USDT"))
        assertEquals("ETH" to "EUR", Tickers.split("eth/eur"))
        assertEquals("SOL" to "USDC", Tickers.split("SOL_USDC"))
        assertEquals("XRP" to "BTC", Tickers.split(" XRP BTC "))
        assertEquals("BTC" to "USDT", Tickers.split("BTC / USDT"))
    }

    /** Three tickers are no pair of one market: a futures contract (BTC-USDT-SWAP) or something else. */
    @Test fun moreThanTwoTickersAreNotAPair() {
        assertNull(Tickers.split("BTC-USDT-SWAP"))
        assertNull(Tickers.split("BTC-ETH-USDT"))
    }

    /** Binance writes its pairs together: the longest quote the pair ends with is its quote. */
    @Test fun pairsWrittenTogetherAreSplitBeforeTheirQuote() {
        assertEquals("BTC" to "USDT", Tickers.split("BTCUSDT"))
        assertEquals("BTC" to "TUSD", Tickers.split("BTCTUSD"))
        assertEquals("ETH" to "FDUSD", Tickers.split("ETHFDUSD"))
        assertEquals("BNB" to "BUSD", Tickers.split("BNBBUSD"))
        assertEquals("USDC" to "USDT", Tickers.split("USDCUSDT"))
        assertEquals("ETH" to "BTC", Tickers.split("ETHBTC"))
        assertEquals("WBTC" to "BTC", Tickers.split("WBTCBTC"))
        assertEquals("SOL" to "BNB", Tickers.split("SOLBNB"))
        assertEquals("ADA" to "EUR", Tickers.split("ADAEUR"))
        assertEquals("1000SATS" to "USDT", Tickers.split("1000SATSUSDT"))
    }

    @Test fun aPairWithoutAQuoteIsNotSplit() {
        assertNull(Tickers.split("USDT"))
        assertNull(Tickers.split("NEWCOINXYZ"))
        assertNull(Tickers.split(""))
    }

    /** What an exchange holds is counted under the coin its ticker is; a dollar coin is held as itself. */
    @Test fun aBalanceIsCountedUnderTheCoinOfItsTicker() {
        assertEquals("bitcoin", none.coin("BTC"))
        assertEquals("ethereum", none.coin(" eth "))
        assertEquals("pepe", none.coin("PEPE"))
        assertEquals("the-open-network", none.coin("TON"))
        assertEquals("tether", none.coin("USDT"))
        assertEquals("usd-coin", none.coin("USDC"))
        // Dollars and other currencies are no coins, and neither is a ticker nobody checked.
        assertNull(none.coin("USD"))
        assertNull(none.coin("EUR"))
        assertNull(none.coin("NOSUCH"))
    }

    @Test fun aBalanceIsCountedUnderTheUsersOwnCoinOfThatSymbol() {
        val own = Tickers(
            listOf(
                Portfolio.Asset("my-token", "MINE", "Mine", "M"),
                Portfolio.Asset("wrapped-bitcoin-other", "BTC", "Other bitcoin", "B"),
            ),
        )
        assertEquals("my-token", own.coin("mine"))
        // The user's own coin of the symbol comes before the catalog's.
        assertEquals("wrapped-bitcoin-other", own.coin("BTC"))
    }

    /** Two coins of the user under one symbol: which one the exchange holds is not known, so neither. */
    @Test fun aSymbolOfSeveralOwnCoinsIsNoCoin() {
        val two = Tickers(
            listOf(
                Portfolio.Asset("luna-old", "LUNA", "Luna", "L"),
                Portfolio.Asset("luna-new", "LUNA", "Luna 2", "L"),
            ),
        )
        assertNull(two.coin("LUNA"))
    }
}
