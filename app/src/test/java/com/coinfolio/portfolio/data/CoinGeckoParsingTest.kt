package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.UserTexts
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the app reads from CoinGecko's answers for live prices and display-currency rates: which values are kept,
 * which are dropped, and which answers are refused whole so the previous prices stay. No network here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinGeckoParsingTest {
    private val invalid get() = UserTexts.get(R.string.coingecko_invalid_data)

    /** The 24-hour moves are kept for the whole app; the summary tests that run later must not see this one. */
    @After fun forgetMarketMoves() {
        for (id in listOf("bitcoin", "unpriced-token")) CoinGeckoClient.CHANGE_24H.remove(id)
    }

    private fun refused(read: () -> Unit): String? = try {
        read()
        fail("the answer was taken")
        null
    } catch (e: IOException) {
        e.message
    }

    @Test fun marketsKeepPositivePricesAndWholeRanks() {
        val snapshot = CoinGeckoClient.parseMarkets(
            """[{"id":"bitcoin","current_price":68400.12,"market_cap_rank":1,"price_change_percentage_24h":-2.5},
            {"id":"ethereum","current_price":3140,"market_cap_rank":2.5},
            {"id":"fresh-listing","current_price":null,"market_cap_rank":null},
            {"id":"dead-token","current_price":0,"market_cap_rank":0},
            {"id":"odd-token","current_price":"12","market_cap_rank":"7"}]""",
            listOf("bitcoin", "ethereum", "fresh-listing", "dead-token", "odd-token", "not-listed"),
        )
        // A coin CoinGecko did not price (or did not list) has no price: never zero, never a guess.
        assertEquals(mapOf("bitcoin" to 68400.12, "ethereum" to 3140.0), snapshot.prices)
        assertEquals(mapOf("bitcoin" to 1), snapshot.ranks)
        assertEquals(-2.5, CoinGeckoClient.CHANGE_24H["bitcoin"]!!, 0.0)
    }

    @Test fun marketsKeepOnlyCoinGeckoImageAddresses() {
        CoinGeckoClient.parseMarkets(
            """[{"id":"parse-test-good","image":"https://coin-images.coingecko.com/coins/images/9/small/a.png"},
            {"id":"parse-test-bad","image":"https://example.com/a.png"}]""",
            listOf("parse-test-good", "parse-test-bad"),
        )
        assertEquals("https://coin-images.coingecko.com/coins/images/9/small/a.png",
            CoinGeckoClient.cachedLogoUrl("parse-test-good"))
        assertNull(CoinGeckoClient.cachedLogoUrl("parse-test-bad"))
    }

    @Test fun eachMarketsPriceSaysItCameFromCoinGeckoAndWhen() {
        val snapshot = CoinGeckoClient.parseMarkets(
            """[{"id":"bitcoin","current_price":68400.12,"last_updated":"2026-12-12T10:15:30.123Z"},
            {"id":"ethereum","current_price":3140,"last_updated":"2026-12-12T12:15:30+02:00"},
            {"id":"solana","current_price":152,"last_updated":"yesterday"},
            {"id":"tron","current_price":0.25,"last_updated":1797070530123},
            {"id":"dogecoin","current_price":0.4},
            {"id":"fresh-listing","current_price":null,"last_updated":"2026-12-12T10:15:30.123Z"}]""",
            listOf("bitcoin", "ethereum", "solana", "tron", "dogecoin", "fresh-listing"),
        )
        val priced = listOf("bitcoin", "ethereum", "solana", "tron", "dogecoin")
        assertEquals(priced.associateWith { PriceSource.COINGECKO }, snapshot.sources)
        // A time that is not a readable date and time is no time; a coin without a price has neither.
        assertEquals(mapOf("bitcoin" to 1_797_070_530_123L, "ethereum" to 1_797_070_530_000L), snapshot.quotedAt)
    }

    @Test fun eachMarketsPriceComesWithItsMoveWhenThatIsANumber() {
        val snapshot = CoinGeckoClient.parseMarkets(
            """[{"id":"bitcoin","current_price":68400.12,"price_change_percentage_24h":-2.5},
            {"id":"ethereum","current_price":3140,"price_change_percentage_24h":null},
            {"id":"solana","current_price":152,"price_change_percentage_24h":"3.1"},
            {"id":"dogecoin","current_price":0.4},
            {"id":"unpriced-token","current_price":null,"price_change_percentage_24h":12}]""",
            listOf("bitcoin", "ethereum", "solana", "dogecoin", "unpriced-token"),
        )
        // A move that is not a number is no move; a coin without a price has none either.
        assertEquals(mapOf("bitcoin" to -2.5), snapshot.changes)
    }

    @Test fun howManyCirculateIsKeptAlsoWithoutAPrice() {
        val snapshot = CoinGeckoClient.parseMarkets(
            """[{"id":"bitcoin","current_price":68400.12,"circulating_supply":19990000.5},
            {"id":"ethereum","current_price":3140,"circulating_supply":null},
            {"id":"solana","current_price":152,"circulating_supply":"5"},
            {"id":"dogecoin","current_price":0.4,"circulating_supply":0},
            {"id":"unpriced-token","current_price":null,"circulating_supply":12}]""",
            listOf("bitcoin", "ethereum", "solana", "dogecoin", "unpriced-token"),
        )
        assertEquals(mapOf("bitcoin" to 19_990_000.5, "unpriced-token" to 12.0), snapshot.supplies)
    }

    @Test fun aMarketsAnswerThatIsNotWhatWasAskedIsRefusedWhole() {
        val ids = listOf("bitcoin")
        val answers = listOf(
            """{"status":{"error_code":429}}""",
            """[{"id":"ethereum","current_price":1}]""",
            """[{"id":"bitcoin","current_price":1},{"id":"bitcoin","current_price":2}]""",
            """[{"current_price":1}]""",
            """["bitcoin"]""",
        )
        for (answer in answers) assertEquals(answer, invalid, refused { CoinGeckoClient.parseMarkets(answer, ids) })
        assertEquals(UserTexts.get(R.string.coingecko_invalid_asset_id),
            refused { CoinGeckoClient.parseMarkets("[]", listOf("Not An Id")) })
    }

    @Test fun ratesAreUnitsPerDollarThroughTether() {
        val rates = CoinGeckoClient.parseFiatRates(
            """{"tether":{"usd":1.0004,"eur":0.9204,"rub":92.04},"bitcoin":{"usd":68400,"eur":62900,"rub":6290000},""" +
                """"ethereum":{"usd":2500,"eur":2300}}""",
        )
        assertEquals(setOf("EUR", "RUB", "BTC", "ETH"), rates.keys)
        assertEquals(0.9204 / 1.0004, rates["EUR"]!!, 1e-12)
        assertEquals(92.04 / 1.0004, rates["RUB"]!!, 1e-12)
        assertEquals(1 / 68400.0, rates["BTC"]!!, 1e-18)
        assertEquals(1 / 2500.0, rates["ETH"]!!, 1e-18)
    }

    /**
     * Every currency a purchase can be paid in gets its rate, and BTC; another code in the answer is not read, and
     * ETH, which the answer has no price of, is left out.
     */
    @Test fun everyCurrencyOfADealGetsItsRate() {
        val tether = Deal.CURRENCIES.withIndex().joinToString(",") { (i, code) -> "\"${code.lowercase()}\":${i + 2}" }
        val answer = """{"tether":{"usd":2,$tether,"xau":0.0004},"bitcoin":{"usd":50000}}"""
        val rates = CoinGeckoClient.parseFiatRates(answer)
        assertEquals(44, Deal.CURRENCIES.size)
        assertEquals(Deal.CURRENCIES.toSet() + "BTC", rates.keys)
        Deal.CURRENCIES.forEachIndexed { i, code -> assertEquals(code, (i + 2) / 2.0, rates[code]!!, 1e-12) }
        assertEquals(1 / 50000.0, rates["BTC"]!!, 1e-18)
        val israel = CoinGeckoClient.parseFiatRates("""{"tether":{"usd":1.0004,"ils":3.7015,"jpy":150.06}}""")
        assertEquals(mapOf("ILS" to 3.7015 / 1.0004, "JPY" to 150.06 / 1.0004), israel)
    }

    /** The rates request: tether, bitcoin and ethereum in USD and in every currency of a deal, in lower case. */
    @Test fun theRatesRequestAsksForEveryCurrencyOfADeal() {
        val path = CoinGeckoClient.fiatRatesPath()
        assertEquals("/simple/price?ids=tether,bitcoin,ethereum", path.substringBefore("&"))
        val asked = path.substringAfter("&vs_currencies=").split(",")
        assertEquals(listOf("usd") + Deal.CURRENCIES.map { it.lowercase() }, asked)
    }

    @Test fun aMissingRateIsLeftOut() {
        assertEquals(
            setOf("EUR"),
            CoinGeckoClient.parseFiatRates("""{"tether":{"usd":1,"eur":0.92,"rub":0}}""").keys,
        )
        // Without tether's dollar price no currency can be worked out; bitcoin's still gives BTC, ethereum's ETH.
        assertEquals(
            setOf("BTC"),
            CoinGeckoClient.parseFiatRates("""{"tether":{"eur":0.92},"bitcoin":{"usd":68400}}""").keys,
        )
        assertEquals(
            mapOf("ETH" to 1 / 2500.0),
            CoinGeckoClient.parseFiatRates("""{"tether":{"eur":0.92},"ethereum":{"usd":2500,"eur":2300}}"""),
        )
        assertEquals(emptyMap<String, Double>(), CoinGeckoClient.parseFiatRates("{}"))
    }

    @Test fun aRateThatIsEndlessOrZeroIsLeftOut() {
        // A dollar price sent as text "Infinity" would make every rate zero, so amounts would show as nothing.
        assertEquals(
            emptyMap<String, Double>(),
            CoinGeckoClient.parseFiatRates(
                """{"tether":{"usd":"Infinity","eur":0.92,"rub":92},"bitcoin":{"usd":"Infinity"}}""",
            ),
        )
        // A vanishing bitcoin price would make its rate endless.
        assertEquals(emptyMap<String, Double>(), CoinGeckoClient.parseFiatRates("""{"bitcoin":{"usd":1e-320}}"""))
        val ether = """{"ethereum":{"usd":1e-320}}"""
        assertEquals(emptyMap<String, Double>(), CoinGeckoClient.parseFiatRates(ether))
        assertEquals(emptyMap<String, Double>(), CoinGeckoClient.parseFiatRates("""{"ethereum":{"usd":0}}"""))
        assertEquals(emptyMap<String, Double>(), CoinGeckoClient.parseFiatRates("""{"ethereum":{"usd":-2500}}"""))
    }

    @Test fun aRatesAnswerWithAnErrorIsRefused() {
        assertEquals(invalid, refused { CoinGeckoClient.parseFiatRates("""{"error":"coin not found"}""") })
        assertEquals(invalid, refused { CoinGeckoClient.parseFiatRates("""{"status":{"error_code":429}}""") })
        assertEquals(invalid, refused { CoinGeckoClient.parseFiatRates("<html>busy</html>") })
    }
}
