package com.coinfolio.portfolio.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * «Где лежит», worked by hand. The portfolio records two bitcoin at $30 000 now: $60 000. Binance holds 1 BTC at
 * $30 100, 10 ETH at $2 000, 500.5 USDT at $1, 2 SOL at $151 and 3 of a token it does not price: $50 902.50. OKX holds
 * 5 ETH at $2 001: $10 005. The portfolio is worth $120 907.50.
 */
class PlacesGoldenTest {
    private val quotes = mapOf("bitcoin" to 30_000.0)

    private val bought = listOf(Portfolio.Purchase("a", "bitcoin", 2.0, 20_000.0, "2024-01-10", 40_000.0))

    private fun recorded(
        purchases: List<Portfolio.Purchase> = bought,
        prices: Map<String, Double> = quotes,
    ): PortfolioAnalytics.Snapshot =
        PortfolioAnalytics.calculate(Portfolio.holdings(purchases, emptyList()), prices, emptyMap())

    private val binance = listOf(
        ExchangeBalance("binance", "BTC", 1.0, 30_100.0),
        ExchangeBalance("binance", "ETH", 10.0, 2_000.0),
        ExchangeBalance("binance", "USDT", 500.5, 1.0),
        ExchangeBalance("binance", "XYZ", 3.0, null),
        ExchangeBalance("binance", "SOL", 2.0, 151.0),
    )
    private val okx = listOf(ExchangeBalance("okx", "ETH", 5.0, 2_001.0))

    private val coins = CoinOfTicker { ticker ->
        mapOf("BTC" to "bitcoin", "ETH" to "ethereum", "SOL" to "solana", "USDT" to "tether")[ticker]
    }

    private fun assets(held: List<ExchangeBalance>, of: PortfolioAnalytics.Snapshot = recorded()) =
        AssetList.of(of, held, coins, emptyMap())

    /** The [places] are those [expected] (the exchange, null for the records, to its value), in order, to the cent. */
    private fun assertPlaces(places: List<Place>, vararg expected: Pair<String?, Double>) {
        assertEquals(expected.map { it.first }, places.map { it.exchange })
        expected.zip(places).forEach { (wanted, place) ->
            assertEquals(wanted.first ?: "records", wanted.second, place.value, CENT)
        }
    }

    /** The records, then Binance, then OKX: each is worth what the hand count says, the largest first. */
    @Test fun thePlacesAreTheRecordsAndEachExchange() {
        val places = Places.of(assets(binance + okx))

        assertPlaces(places, null to 60_000.0, "binance" to 50_902.5, "okx" to 10_005.0)
        // 60 000, 50 902.50 and 10 005 of 120 907.50.
        assertEquals(49.6247, places[0].share, SHARE)
        assertEquals(42.1004, places[1].share, SHARE)
        assertEquals(8.2749, places[2].share, SHARE)
    }

    /** Old sums, new figures: the places add up to the value the home page shows, and their shares to the whole. */
    @Test fun togetherThePlacesAreThePortfoliosValue() {
        val assets = assets(binance + okx)
        val places = Places.of(assets)

        assertEquals(120_907.5, assets.value!!, 0.0)
        assertEquals(assets.value!!, places.sumOf { it.value }, CENT)
        assertEquals(100.0, places.sumOf { it.share }, SHARE)
    }

    /** An exchange worth more than the records comes before them. */
    @Test fun theLargestPlaceIsFirst() {
        val whale = listOf(ExchangeBalance("okx", "BTC", 3.0, 30_000.0))

        assertPlaces(Places.of(assets(binance + whale)), "okx" to 90_000.0, null to 60_000.0, "binance" to 50_902.5)
    }

    /** Worth the same, the records are before the exchange, and the exchanges are in the order they are read in. */
    @Test fun ofPlacesWorthTheSameTheRecordsAreFirst() {
        val same = listOf(
            ExchangeBalance("okx", "BTC", 2.0, 30_000.0),
            ExchangeBalance("binance", "ETH", 30.0, 2_000.0),
        )

        assertPlaces(Places.of(assets(same)), null to 60_000.0, "okx" to 60_000.0, "binance" to 60_000.0)
    }

    /** A portfolio that records nothing is all on its exchanges: the records are no place of it. */
    @Test fun withNothingRecordedThePlacesAreTheExchanges() {
        val places = Places.of(assets(binance + okx, recorded(emptyList())))

        assertPlaces(places, "binance" to 50_902.5, "okx" to 10_005.0)
        assertEquals(100.0, places.sumOf { it.share }, SHARE)
        // 50 902.50 of 60 907.50.
        assertEquals(83.5735, places[0].share, SHARE)
    }

    /** With no exchange, or with exchanges that hold nothing priced, all is in one place: there is nothing to show. */
    @Test fun withoutAnExchangeThatHoldsSomethingThereAreNoPlaces() {
        assertEquals(emptyList<Place>(), Places.of(assets(emptyList())))
        val unpriced = listOf(ExchangeBalance("binance", "XYZ", 3.0, null), ExchangeBalance("okx", "ETH", 0.0, 2_000.0))
        assertEquals(emptyList<Place>(), Places.of(assets(unpriced)))
    }

    /** An exchange that holds nothing priced is no place beside one that does. */
    @Test fun anExchangeWorthNothingIsLeftOut() {
        val places = Places.of(assets(okx + ExchangeBalance("binance", "XYZ", 3.0, null)))

        assertPlaces(places, null to 60_000.0, "okx" to 10_005.0)
    }

    /** While a coin recorded has no quote the portfolio's value is not known, and neither are the places' shares. */
    @Test fun whileTheValueIsNotKnownThereAreNoPlaces() {
        val purchases = bought + Portfolio.Purchase("b", "solana", 10.0, 100.0, "2024-02-01", 1_000.0)
        val unknown = assets(binance + okx, recorded(purchases))

        assertEquals(null, unknown.value)
        assertEquals(emptyList<Place>(), Places.of(unknown))
    }

    private companion object {
        const val CENT = 0.005

        /** A share is checked to the fourth decimal of a percent. */
        const val SHARE = 0.00005
    }
}
