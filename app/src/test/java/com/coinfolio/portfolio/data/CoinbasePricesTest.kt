package com.coinfolio.portfolio.data

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Coinbase's public statistics as a fallback in dollars: what is read from its answer, which coins may borrow its
 * price, and where it stands in the chain (after the main source, before Binance and OKX). No network here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinbasePricesTest {
    /** Pairs as Coinbase's /products/stats gives them: numbers as text, the last 24 hours and 30 days. */
    private fun pair(open: String?, last: String?, volume: String?): String {
        val day = listOfNotNull(
            open?.let { "\"open\":\"$it\"" },
            last?.let { "\"last\":\"$it\"" },
            volume?.let { "\"volume\":\"$it\"" },
        ).joinToString(",")
        return """{"stats_30day":{"volume":"1000"},"stats_24hour":{$day}}"""
    }

    @Test fun eachUsdPairGivesItsLastPriceAndItsMoveOverADay() {
        val usd = CoinbasePrices.usd(
            """{"BTC-USD":${pair("46945.55", "47786.82", "7227.9")},
            "ETH-USD":${pair("1500", "1461.22", "68648.3")},
            "BTC-EUR":${pair("40000", "41000", "10")},
            "SOL-USDC":${pair("50", "57.75", "10")},
            "SOL-USDT":${pair("50", "57.70", "10")}}""",
        )
        assertEquals(setOf("BTC", "ETH"), usd.keys)
        assertEquals(47786.82, usd.getValue("BTC").price, 0.0)
        assertEquals((47786.82 / 46945.55 - 1) * 100, usd.getValue("BTC").change, 1e-9)
        assertEquals(1461.22, usd.getValue("ETH").price, 0.0)
        assertEquals(-2.585333333, usd.getValue("ETH").change, 1e-6)
    }

    @Test fun aPairNotTradedForADayOrWithoutARealPriceGivesNone() {
        val usd = CoinbasePrices.usd(
            """{"IDLE-USD":${pair("2", "2.1", "0")},
            "NOVOLUME-USD":${pair("2", "2.1", null)},
            "ZERO-USD":${pair("2", "0", "5")},
            "NOLAST-USD":${pair("2", null, "5")},
            "TEXT-USD":${pair("2", "n/a", "5")},
            "ENDLESS-USD":${pair("2", "1e400", "5")},
            "NEGATIVE-USD":${pair("2", "-3", "5")},
            "NODAY-USD":{"stats_30day":{"volume":"5"}},
            "FLAT-USD":"oops",
            "BTC-USD":${pair("47000", "47786.82", "7227.9")}}""",
        )
        assertEquals(setOf("BTC"), usd.keys)
    }

    @Test fun withoutAPriceADayBeforeThePriceStandsWithoutAMove() {
        val usd = CoinbasePrices.usd(
            """{"A-USD":${pair("0", "1.5", "5")},"B-USD":${pair(null, "2.5", "5")},
            "C-USD":${pair("Infinity", "3.5", "5")}}""",
        )
        assertEquals(mapOf("A" to 1.5, "B" to 2.5, "C" to 3.5), usd.mapValues { it.value.price })
        assertTrue(usd.values.all { it.change.isNaN() })
    }

    @Test fun aDamagedAnswerIsAnErrorAndAnErrorAnswerGivesNothing() {
        val thrown = runCatching { CoinbasePrices.usd("<html>busy</html>") }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is JSONException)
        assertEquals(emptyMap<String, CoinbasePrices.Quote>(), CoinbasePrices.usd("""{"message":"NotFound"}"""))
    }

    private val stats = mapOf(
        "BTC" to CoinbasePrices.Quote(47786.82, 1.79),
        "ETH" to CoinbasePrices.Quote(1461.22, Double.NaN),
        "GALA" to CoinbasePrices.Quote(0.0011, 3.0),
        "OBSCURE" to CoinbasePrices.Quote(9.0, 1.0),
    )

    @Test fun aCoinbasePriceNamesCoinbaseTheTimeItArrivedAndItsMove() {
        var now = 1_000L
        val coinbase = CoinbasePrices.provider({ now = 2_000L; stats }, { now })
        val answer = coinbase.quotes(setOf("bitcoin", "ethereum"))
        assertEquals(mapOf("bitcoin" to 47786.82, "ethereum" to 1461.22), answer.prices)
        assertEquals(mapOf("bitcoin" to PriceSource.COINBASE, "ethereum" to PriceSource.COINBASE), answer.sources)
        assertEquals(mapOf("bitcoin" to 2_000L, "ethereum" to 2_000L), answer.quotedAt)
        // Ether's open is unknown: its price stands without a move.
        assertEquals(mapOf("bitcoin" to 1.79), answer.changes)
    }

    @Test fun onlyCuratedCoinsBorrowACoinbasePriceAndGalaIsAnotherTokenThere() {
        val coinbase = CoinbasePrices.provider({ stats })
        // Coinbase's GALA is the retired «Gala V1»; a coin without a curated ticker never takes a shared one.
        val answer = coinbase.quotes(setOf("bitcoin", "gala", "obscure-token"))
        assertEquals(mapOf("bitcoin" to 47786.82), answer.prices)
    }

    @Test fun coinbaseIsNotAskedWithoutACuratedCoin() {
        var asked = 0
        val coinbase = CoinbasePrices.provider({ asked++; stats })
        assertEquals(emptyMap<String, Double>(), coinbase.quotes(setOf("gala", "obscure-token")).prices)
        assertEquals(0, asked)
    }

    @Test fun coinbaseComesAfterTheMainSourceAndBeforeBinanceAndOkx() {
        val asked = mutableListOf<String>()
        val nothing = PriceProvider { CoinGeckoClient.MarketSnapshot(emptyMap(), emptyMap()) }
        val coinbase = CoinbasePrices.provider({
            asked += "coinbase"
            mapOf("BTC" to CoinbasePrices.Quote(47786.0, 2.0))
        })
        val exchanges = ExchangePrices.fallbacks(
            { asked += "binance"; mapOf("BTC" to 1.0, "ETH" to 3140.0) },
            { asked += "okx"; mapOf("ETH" to 2.0, "SOL" to 150.0) },
        )
        val ids = setOf("bitcoin", "ethereum", "solana")
        val snapshot = PriceChain.ask(listOf(nothing, coinbase) + exchanges, ids).snapshot!!
        assertEquals(listOf("coinbase", "binance", "okx"), asked)
        assertEquals(mapOf("bitcoin" to 47786.0, "ethereum" to 3140.0, "solana" to 150.0), snapshot.prices)
        assertEquals(
            mapOf("bitcoin" to PriceSource.COINBASE, "ethereum" to PriceSource.BINANCE, "solana" to PriceSource.OKX),
            snapshot.sources,
        )
        assertEquals(mapOf("bitcoin" to 2.0), snapshot.changes)
    }

    @Test fun aFailingCoinbaseAddsNothingAndBinanceIsStillAsked() {
        val nothing = PriceProvider { CoinGeckoClient.MarketSnapshot(emptyMap(), emptyMap()) }
        val coinbase = CoinbasePrices.provider({ throw java.io.IOException("HTTP 503") })
        val exchanges = ExchangePrices.fallbacks({ mapOf("BTC" to 68400.0) }, { emptyMap() })
        val snapshot = PriceChain.ask(listOf(nothing, coinbase) + exchanges, setOf("bitcoin")).snapshot!!
        assertEquals(mapOf("bitcoin" to 68400.0), snapshot.prices)
        assertEquals(mapOf("bitcoin" to PriceSource.BINANCE), snapshot.sources)
    }

    @Test fun theSourcesAreSaidInTheOrderTheyAreAsked() {
        assertEquals(listOf(PriceSource.COINGECKO, PriceSource.COINBASE, PriceSource.BINANCE, PriceSource.OKX),
            PriceSource.entries.toList())
        assertEquals(PriceSource.COINBASE, PriceSource.named("coinbase"))
        assertEquals("Coinbase", PriceSource.COINBASE.title)
    }
}
