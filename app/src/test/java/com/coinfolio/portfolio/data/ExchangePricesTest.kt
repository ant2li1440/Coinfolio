package com.coinfolio.portfolio.data

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Public Binance/OKX tickers for coins CoinGecko did not price: what is read from each answer, which
 * coins may borrow an exchange price at all, and which exchange is asked when. No network here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangePricesTest {
    @Test fun binanceGivesTheUsdtPairOfEachBaseTicker() {
        val usdt = ExchangePrices.binanceUsdt(
            """[{"symbol":"BTCUSDT","price":"68400.10"},{"symbol":"ETHBTC","price":"0.046"},
            {"symbol":"ETHUSDT","price":"3140.5"},{"symbol":"SOLUSDC","price":"150"},
            {"symbol":"DEADUSDT","price":"0.00000000"},{"symbol":"BADUSDT","price":"n/a"},
            {"symbol":"NEGUSDT","price":"-1"},{"price":"5"}]""",
        )
        assertEquals(mapOf("BTC" to 68400.10, "ETH" to 3140.5), usdt)
    }

    @Test fun okxGivesTheLastPriceOfEachUsdtPair() {
        val usdt = ExchangePrices.okxUsdt(
            """{"code":"0","data":[{"instId":"BTC-USDT","last":"68390.2"},{"instId":"BTC-USDC","last":"68380"},
            {"instId":"TON-USDT","last":"5.21"},{"instId":"ZERO-USDT","last":"0"},{"instId":"X-USDT"}]}""",
        )
        assertEquals(mapOf("BTC" to 68390.2, "TON" to 5.21), usdt)
        assertEquals(emptyMap<String, Double>(), ExchangePrices.okxUsdt("""{"code":"50011","msg":"busy"}"""))
    }

    @Test fun aPriceThatIsNotFiniteIsNotAPrice() {
        // Text such as "Infinity" or "1e400" reads as an endless number; such a price is left out, never shown.
        assertEquals(
            mapOf("BTC" to 68400.1),
            ExchangePrices.binanceUsdt(
                """[{"symbol":"BTCUSDT","price":"68400.1"},{"symbol":"INFUSDT","price":"Infinity"},
                {"symbol":"BIGUSDT","price":"1e400"},{"symbol":"NANUSDT","price":"NaN"}]""",
            ),
        )
        assertEquals(
            mapOf("BTC" to 68390.2),
            ExchangePrices.okxUsdt(
                """{"data":[{"instId":"BTC-USDT","last":"68390.2"},{"instId":"INF-USDT","last":"Infinity"},
                {"instId":"BIG-USDT","last":"1e400"},{"instId":"NAN-USDT","last":"NaN"}]}""",
            ),
        )
    }

    @Test fun aDamagedAnswerIsAnError() {
        for (read in listOf<(String) -> Map<String, Double>>(ExchangePrices::binanceUsdt, ExchangePrices::okxUsdt)) {
            val thrown = runCatching { read("<html>busy</html>") }.exceptionOrNull()
            assertTrue(thrown.toString(), thrown is JSONException)
        }
    }

    /** The exchanges as the app asks them: after a main source that priced nothing. */
    private fun borrowed(ids: List<String>, binance: () -> Map<String, Double>, okx: () -> Map<String, Double>) =
        PriceChain.ask(listOf(nothing) + ExchangePrices.fallbacks(binance, okx), ids.toSet()).snapshot!!.prices

    private val nothing = PriceProvider { CoinGeckoClient.MarketSnapshot(emptyMap(), emptyMap()) }

    @Test fun onlyCuratedCoinsBorrowAnExchangePriceAndBinanceIsAskedFirst() {
        val asked = mutableListOf<String>()
        val prices = borrowed(
            listOf("bitcoin", "ethereum", "obscure-token"),
            { asked += "binance"; mapOf("BTC" to 68400.0, "OBSCURE" to 9.0) },
            { asked += "okx"; mapOf("BTC" to 1.0, "ETH" to 3140.0) },
        )
        // OKX fills only what Binance missed; a coin without a curated ticker never takes a shared one.
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), prices)
        assertEquals(listOf("binance", "okx"), asked)
    }

    @Test fun okxIsNotAskedWhenBinancePricedEveryCuratedCoin() {
        val asked = mutableListOf<String>()
        val prices = borrowed(
            listOf("bitcoin", "obscure-token"),
            { asked += "binance"; mapOf("BTC" to 68400.0) },
            { asked += "okx"; emptyMap() },
        )
        assertEquals(mapOf("bitcoin" to 68400.0), prices)
        assertEquals(listOf("binance"), asked)
    }

    @Test fun aFailingExchangeAddsNothingAndTheOtherIsStillAsked() {
        val failing: () -> Map<String, Double> = { throw java.io.IOException("HTTP 451") }
        assertEquals(mapOf("bitcoin" to 68390.0), borrowed(listOf("bitcoin"), failing, { mapOf("BTC" to 68390.0) }))
        assertEquals(mapOf("bitcoin" to 68400.0), borrowed(listOf("bitcoin"), { mapOf("BTC" to 68400.0) }, failing))
        assertEquals(emptyMap<String, Double>(), borrowed(listOf("bitcoin"), failing, failing))
    }

    @Test fun anExchangePriceNamesItsExchangeAndTheTimeItsTickersArrived() {
        var now = 1_000L
        val (binance, okx) = ExchangePrices.fallbacks(
            { now = 2_000L; mapOf("BTC" to 68400.0) },
            { now = 3_000L; mapOf("ETH" to 3140.0) },
            { now },
        )
        val fromBinance = binance.quotes(setOf("bitcoin", "ethereum"))
        assertEquals(mapOf("bitcoin" to PriceSource.BINANCE), fromBinance.sources)
        assertEquals(mapOf("bitcoin" to 2_000L), fromBinance.quotedAt)
        val fromOkx = okx.quotes(setOf("ethereum"))
        assertEquals(mapOf("ethereum" to PriceSource.OKX), fromOkx.sources)
        assertEquals(mapOf("ethereum" to 3_000L), fromOkx.quotedAt)
    }

    @Test fun noExchangeIsAskedWithoutACuratedCoin() {
        val asked = mutableListOf<String>()
        val prices = borrowed(
            listOf("obscure-token"),
            { asked += "binance"; emptyMap() },
            { asked += "okx"; emptyMap() },
        )
        assertEquals(emptyMap<String, Double>(), prices)
        assertEquals(emptyList<String>(), asked)
    }
}
