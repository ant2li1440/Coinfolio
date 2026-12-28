package com.coinfolio.portfolio.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The list of assets and «Где лежит» when the records account for what an exchange holds (the purchases worked out
 * of its history are among them), by hand. The records: 2 bitcoin written down by the user, and from Binance's
 * history 1 bitcoin and 10 ether. At $30 000 and $2 000 they are worth $110 000. Binance holds that bitcoin (at its
 * own $30 100) and those ether (at $2 010), 2 SOL at $151 and 3 of a token it does not price; OKX holds 5 ether at
 * $2 001 that no record accounts for. The portfolio is worth 110 000 + 302 + 10 005 = $120 307: nothing twice.
 */
class AssetListCountedTest {
    private val quotes = mapOf("bitcoin" to 30_000.0, "ethereum" to 2_000.0)

    private val own = Portfolio.Purchase("a", "bitcoin", 2.0, 20_000.0, "2024-01-10", 40_000.0)
    private val fromBinance = listOf(
        Portfolio.Purchase("trade_1", "bitcoin", 1.0, 25_000.0, "2024-02-01", 25_000.0),
        Portfolio.Purchase("trade_2", "ethereum", 10.0, 1_500.0, "2024-02-02", 15_000.0),
    )

    private fun records(
        purchases: List<Portfolio.Purchase> = listOf(own) + fromBinance,
        operations: List<Portfolio.BalanceOperation> = emptyList(),
        prices: Map<String, Double> = quotes,
    ): PortfolioAnalytics.Snapshot =
        PortfolioAnalytics.calculate(Portfolio.holdings(purchases, operations), prices, emptyMap())

    private val bitcoinThere = ExchangeBalance("binance", "BTC", 1.0, 30_100.0, true)
    private val etherThere = ExchangeBalance("binance", "ETH", 10.0, 2_010.0, true)
    private val binance = listOf(
        bitcoinThere,
        etherThere,
        ExchangeBalance("binance", "SOL", 2.0, 151.0),
        ExchangeBalance("binance", "XYZ", 3.0, null),
    )
    private val etherOnOkx = ExchangeBalance("okx", "ETH", 5.0, 2_001.0)

    private val coins = CoinOfTicker { ticker ->
        mapOf("BTC" to "bitcoin", "ETH" to "ethereum", "SOL" to "solana")[ticker]
    }

    private fun assets(held: List<ExchangeBalance>, of: PortfolioAnalytics.Snapshot = records()) =
        AssetList.of(of, held, coins, emptyMap())

    private fun AssetList.line(coin: String) = lines.single { it.coin == coin }

    @Test fun whatTheRecordsAccountForIsNotAddedToThem() {
        val assets = assets(binance + etherOnOkx)

        assertEquals(120_307.0, assets.value!!, CENT)
        assertEquals("SOL and the ether on OKX", 10_307.0, assets.heldValue, CENT)
        assertEquals(listOf("XYZ"), assets.unpriced)
        assertTrue(assets.held)
        assertEquals(80_000.0, assets.recorded.invested, CENT)
    }

    @Test fun aCoinTheRecordsAccountForIsWorthWhatTheyMakeIt() {
        val bitcoin = assets(binance + etherOnOkx).line("bitcoin")

        assertEquals("At the app's price, not the exchange's", 90_000.0, bitcoin.value!!, CENT)
        assertEquals(0.0, bitcoin.heldValue!!, 0.0)
        assertEquals(1.0, bitcoin.heldQuantity, 0.0)
        assertEquals(0.0, bitcoin.addedQuantity, 0.0)
        assertTrue(bitcoin.added.isEmpty())
        assertTrue(bitcoin.inRecords)
        assertEquals("The two bitcoin written down by hand", 60_000.0, bitcoin.besideValue, CENT)
        assertEquals(listOf("binance"), bitcoin.exchanges)
        assertEquals("A third of the three bitcoin", 30_000.0, bitcoin.countedValue, CENT)
        assertEquals(30_000.0, bitcoin.worth(bitcoinThere)!!, CENT)
        assertEquals("As the exchange prices it", 30_100.0, bitcoin.heldPrice!!, CENT)
    }

    @Test fun aCoinHeldOverTheRecordsTooAddsOnlyThat() {
        val ether = assets(binance + etherOnOkx).line("ethereum")

        assertEquals(20_000.0 + 10_005.0, ether.value!!, CENT)
        assertEquals(10_005.0, ether.heldValue!!, CENT)
        assertEquals(15.0, ether.heldQuantity, 0.0)
        assertEquals(5.0, ether.addedQuantity, 0.0)
        assertEquals(listOf(etherOnOkx), ether.added)
        assertFalse("No record beside Binance's ten", ether.twice)
        assertEquals(0.0, ether.besideValue, 0.0)
        assertEquals(20_000.0, ether.countedValue, CENT)
        assertEquals(20_000.0, ether.worth(etherThere)!!, CENT)
        assertEquals(10_005.0, ether.worth(etherOnOkx)!!, CENT)
    }

    /** The user wrote two bitcoin down: they may be the one on Binance and another. The ether are Binance's alone. */
    @Test fun onlyRecordsBesideTheExchangesMayCountTheSameCoinsTwice() {
        val assets = assets(binance)

        assertTrue(assets.line("bitcoin").twice)
        assertFalse(assets.line("ethereum").twice)
        assertFalse("Nothing is recorded of it", assets.line("solana").twice)
        assertTrue("A balance no record accounts for", assets(listOf(etherOnOkx)).line("ethereum").twice)
        assertFalse("No exchange holds it", assets(emptyList()).line("bitcoin").twice)
    }

    /** Of the bitcoin bought on Binance 0.4 were sent to a Ledger, where 0.1 has not come yet or is gone. */
    @Test fun coinsOnTheirWayToAWalletAreNotCountedTwice() {
        val recorded = records(purchases = fromBinance)
        val left = ExchangeBalance("binance", "BTC", 0.6, 30_100.0, true)
        val stored = ExchangeBalance("wallet/1", "BTC", 0.3, 30_050.0, true, "bitcoin")
        fun line(away: Map<String, Double>) =
            AssetList.of(recorded, listOf(left, stored), coins, emptyMap(), away).line("bitcoin")

        val told = line(mapOf("bitcoin" to 0.1))
        assertFalse("All of what is recorded is accounted for", told.twice)
        assertEquals(30_000.0, told.value!!, CENT)
        assertEquals("What nobody holds is beside", 3_000.0, told.besideValue, CENT)
        assertTrue("Not told of, it may be the user's own record", line(emptyMap()).twice)
        assertTrue("More is recorded than that", line(mapOf("bitcoin" to 0.05, "ethereum" to 5.0)).twice)
    }

    @Test fun aBalanceWithNoRecordOfItsCoinIsHeldWhateverItSays() {
        val sol = ExchangeBalance("binance", "SOL", 2.0, 151.0, true)

        val line = assets(listOf(sol)).line("solana")

        assertEquals(listOf(sol), line.added)
        assertFalse(line.inRecords)
        assertEquals(0.0, line.besideValue, 0.0)
        assertEquals(302.0, line.value!!, CENT)
        assertEquals(302.0, line.worth(sol)!!, CENT)
        assertEquals(0.0, line.countedValue, 0.0)
    }

    @Test fun whatTheRecordsTookFromAnExchangeLiesThere() {
        val places = Places.of(assets(binance + etherOnOkx))

        // Binance: its bitcoin and ether as the records value them, and SOL at its own price.
        assertEquals(listOf(null, "binance", "okx"), places.map { it.exchange })
        assertEquals(60_000.0, places[0].value, CENT)
        assertEquals(50_302.0, places[1].value, CENT)
        assertEquals(10_005.0, places[2].value, CENT)
        assertEquals(120_307.0, places.sumOf { it.value }, CENT)
        assertEquals(100.0, places.sumOf { it.share }, 1e-9)
    }

    @Test fun aPortfolioThatIsItsExchangeAloneIsAllThere() {
        val assets = assets(listOf(bitcoinThere, etherThere), records(purchases = fromBinance))

        assertEquals(50_000.0, assets.value!!, CENT)
        assertEquals(0.0, assets.heldValue, 0.0)
        assertFalse("Nothing is held over the records", assets.held)
        val places = Places.of(assets)
        assertEquals(listOf<String?>("binance"), places.map { it.exchange })
        assertEquals(50_000.0, places.single().value, CENT)
        assertEquals(100.0, places.single().share, 1e-9)
    }

    /**
     * Changes taken as differences of balances are off by the last digit a computer keeps: the records then hold
     * a hair less than the 0.3 the exchange does (0.1 and 0.19999999999999998), or a hair more. They are the same
     * coins.
     */
    @Test fun sumsMadeInAnotherOrderAreTheSameCoins() {
        for (second in listOf(0.3 - 0.1, 0.20000000000000004)) {
            val bought = listOf(
                Portfolio.Purchase("trade_1", "bitcoin", 0.1, 25_000.0, "2024-02-01", 2_500.0),
                Portfolio.Purchase("trade_2", "bitcoin", second, 26_000.0, "2024-02-03", 5_200.0),
            )
            val there = ExchangeBalance("binance", "BTC", 0.3, 30_100.0, true)

            val assets = assets(listOf(there), records(purchases = bought))

            assertFalse("$second", assets.line("bitcoin").twice)
            assertEquals("$second", 0.0, assets.line("bitcoin").besideValue, 0.0)
            assertEquals("$second", listOf<String?>("binance"), Places.of(assets).map { it.exchange })
            assertEquals("$second", 9_000.0, Places.of(assets).single().value, CENT)
        }
        val more = Portfolio.Purchase("trade_3", "bitcoin", 0.1 + 0.20000000000000004, 1.0, "2024-02-01")
        val recorded = records(purchases = listOf(more)).rows.single().holding.quantity
        assertTrue("A hair more than the exchange's 0.3 is recorded then: $recorded", recorded > 0.3)
    }

    /** Three coins all on the exchange: whatever order their values are added in, nothing is left to the records. */
    @Test fun aPortfolioAllOnItsExchangeLeavesExactlyNothingToTheRecords() {
        val bought = listOf(
            Portfolio.Purchase("trade_1", "bitcoin", 1.0, 0.1, "2024-02-01", 0.1),
            Portfolio.Purchase("trade_2", "ethereum", 1.0, 0.2, "2024-02-01", 0.2),
            Portfolio.Purchase("trade_3", "solana", 1.0, 0.3, "2024-02-01", 0.3),
        )
        val prices = mapOf("bitcoin" to 0.1, "ethereum" to 0.2, "solana" to 0.3)
        val there = listOf("BTC", "ETH", "SOL").map { ExchangeBalance("binance", it, 1.0, null, true) }

        val places = Places.of(assets(there, records(purchases = bought, prices = prices)))

        assertEquals(listOf<String?>("binance"), places.map { it.exchange })
        assertEquals(100.0, places.single().share, 1e-9)
    }

    /** A balance the records account for needs no price of the exchange's: it is not one "without a price". */
    @Test fun whatTheRecordsAccountForIsNeverWithoutAPrice() {
        val there = ExchangeBalance("binance", "BTC", 1.0, null, true)

        val assets = assets(listOf(there, ExchangeBalance("okx", "XYZ", 3.0, null)))

        assertEquals(listOf("XYZ"), assets.unpriced)
        assertEquals(90_000.0, assets.line("bitcoin").value!!, CENT)
        assertEquals(30_000.0, assets.line("bitcoin").worth(there)!!, CENT)
    }

    /** The user wrote a sale of 0.4 down by hand: the records hold less than the exchange was seen to. */
    @Test fun anExchangeIsNeverGivenMoreThanTheRecordsHold() {
        val sold = Portfolio.BalanceOperation.sale("s", "bitcoin", 0.4, 29_000.0, 11_600.0, "2024-03-01", "")
        val assets = assets(listOf(bitcoinThere), records(listOf(fromBinance[0]), listOf(sold)))

        val line = assets.line("bitcoin")

        assertEquals(18_000.0, line.value!!, CENT)
        assertEquals(18_000.0, line.countedValue, CENT)
        assertEquals(18_000.0, line.worth(bitcoinThere)!!, CENT)
        assertEquals(listOf<String?>("binance"), Places.of(assets).map { it.exchange })
        assertFalse(line.twice)
    }

    @Test fun withoutAPriceWhatTheRecordsAccountForIsWorthNothingKnown() {
        val assets = assets(listOf(bitcoinThere), records(purchases = listOf(fromBinance[0]), prices = emptyMap()))

        val line = assets.line("bitcoin")

        assertNull(line.value)
        assertNull("The exchange's own price is not taken for it", line.worth(bitcoinThere))
        assertEquals(0.0, line.countedValue, 0.0)
        assertNull(assets.value)
        assertTrue(Places.of(assets).isEmpty())
    }

    private companion object {
        const val CENT = 0.005
    }
}
