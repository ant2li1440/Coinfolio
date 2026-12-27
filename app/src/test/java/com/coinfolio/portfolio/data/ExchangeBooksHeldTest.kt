package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the exchanges counted in a portfolio add to its records, from what the phone keeps of each: which exchanges
 * are counted, when one is ready to be, whose coin a ticker is, where the prices come from, and what is left to an
 * exchange's balance alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeBooksHeldTest : ExchangeBooksHeldStories() {
    private val binance = Exchanges.BINANCE
    private val bybit = Exchanges.BYBIT

    /** Binance: 1000 USDT there, 0.01 BTC bought with 600 of them, and both seen after. */
    private fun aPurchaseOnBinance(book: String? = null) {
        connect(binance, book)
        sees(binance, at("2024-03-05"), "USDT 400 at 1", "BTC 0.01 at 61000")
        reads(binance, buy("BTC-USDT", at("2024-03-05", 11), 0.01, 60_000.0))
    }

    private val purchaseOnBinance = listOf(
        "2024-03-05 bought 0.01 bitcoin for 600.00",
        "2024-03-05 bought 400 tether for 400.00 ~",
        "2024-03-05 bought 600 tether for 600.00 ~",
        "2024-03-05 sold 600 tether for 600.00 (Binance)",
    )

    @Test fun anExchangeCountedInThePortfolioAddsWhatItsHistoryComesTo() {
        aPurchaseOnBinance()

        val reading = held()

        assertEquals(purchaseOnBinance, said(reading.records))
        assertEquals(mapOf(binance to setOf("USDT", "BTC")), reading.records.covered)
        assertTrue(reading.records.covers(binance, "BTC"))
        assertFalse(reading.records.covers(binance, "ETH"))
        assertFalse(reading.records.covers(bybit, "BTC"))
        assertEquals(emptySet<Pair<Leg, String>>(), reading.unpriced)
    }

    @Test fun itAddsNothingToAnotherPortfolio() {
        aPurchaseOnBinance("second")

        assertTrue(held(null).records.same(HeldRecords.NONE))
        assertTrue(held("third").records.same(HeldRecords.NONE))
        assertEquals(purchaseOnBinance, said(held("second").records))
    }

    @Test fun anExchangeWhoseTradesAreNotReadThroughYetAddsNothing() {
        connect(binance)
        sees(binance, at("2024-03-05"), "USDT 400 at 1", "BTC 0.01 at 61000")

        assertTrue("Not read at all", held().records.same(HeldRecords.NONE))
        assertEquals(emptyMap<String, Set<String>>(), held().records.covered)

        reads(binance, more = true)
        assertTrue("Read half-way", held().records.same(HeldRecords.NONE))

        reads(binance, buy("BTC-USDT", at("2024-03-05", 11), 0.01, 60_000.0))
        assertEquals(purchaseOnBinance, said(held().records))
    }

    @Test fun aHistoryReadHalfWayAddsNothingWhateverTradesItHas() {
        connect(binance)
        sees(binance, at("2024-03-05"), "USDT 400 at 1", "BTC 0.01 at 61000")

        reads(binance, buy("BTC-USDT", at("2024-03-05", 11), 0.004, 60_000.0), more = true)

        assertTrue(held().records.same(HeldRecords.NONE))
    }

    @Test fun anExchangeReadThroughThatHasNoTradeIsCountedByWhatItWasSeenToHold() {
        connect(binance)
        sees(binance, at("2024-03-05"), "BTC 0.01 at 61000")

        reads(binance)

        assertEquals(listOf("2024-03-05 bought 0.01 bitcoin for 610.00 ~"), said(held().records))
    }

    @Test fun anExchangeWhoseTradesTheAppDoesNotReadIsCountedByWhatItWasSeenToHold() {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")

        val records = held().records

        assertEquals(listOf("2024-03-05 bought 0.5 bitcoin for 30000.00 ~"), said(records))
        assertEquals(mapOf(bybit to setOf("BTC")), records.covered)
    }

    @Test fun whichExchangesHaveTheirTradesRead() {
        val key = Exchanges.Credentials("key", "secret", "phrase")

        for (exchange in Exchanges.ALL) {
            assertEquals(exchange, tradeSourceOf(exchange, key) != null, readsTrades(exchange))
        }
        assertTrue(readsTrades(binance))
        assertFalse(readsTrades(bybit))
    }

    @Test fun theExchangesOfAPortfolioAreAddedOneAfterAnother() {
        connect(bybit)
        connect(Exchanges.KRAKEN)
        sees(Exchanges.KRAKEN, at("2024-03-04"), "BTC 0.2 at 50000")
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000", "ETH 1 at 3000")

        val records = held().records

        assertEquals(
            listOf(
                "2024-03-04 bought 0.2 bitcoin for 10000.00 ~",
                "2024-03-05 bought 0.5 bitcoin for 30000.00 ~",
                "2024-03-05 bought 1 ethereum for 3000.00 ~",
            ),
            said(records),
        )
        assertEquals(mapOf(bybit to setOf("BTC", "ETH"), Exchanges.KRAKEN to setOf("BTC")), records.covered)
        // The first exchange's price of a coin both hold.
        assertEquals(mapOf("bitcoin" to 60_000.0, "ethereum" to 3_000.0), records.quotes)
        assertEquals("Each record has an id of its own", 3, records.purchases.distinctBy { it.id }.size)
        assertEquals(records.purchases.map { it.id }.toSet(), records.estimated)
        assertEquals("In the order of the exchanges", listOf(0.5, 1.0, 0.2), records.purchases.map { it.quantity })
    }

    @Test fun theCoinTheUserKeepsUnderATickerIsTheOneCounted() {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        val own = listOf(Portfolio.Asset("wrapped-thing", "btc", "A coin called BTC", "W"))

        val records = held(own = own).records

        assertEquals(listOf("2024-03-05 bought 0.5 wrapped-thing for 30000.00 ~"), said(records))
        assertEquals(mapOf("wrapped-thing" to 60_000.0), records.quotes)
    }

    /** A reading whose change the history did not get (it could not be written): ETH is in the balances alone. */
    @Test fun aPriceIsToldOnlyOfWhatTheRecordsAccountFor() {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        val balances = """[{"asset":"BTC","quantity":0.5,"price":60000},{"asset":"ETH","quantity":2,"price":3000}]"""
        context.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE).edit()
            .putString("snapshot/$bybit", """{"at":${at("2024-03-06")},"balances":$balances}""").commit()

        val records = held().records

        assertEquals(mapOf(bybit to setOf("BTC")), records.covered)
        assertEquals(mapOf("bitcoin" to 60_000.0), records.quotes)
    }

    @Test fun anAssetNoCoinIsKnownByIsLeftToItsBalance() {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000", "ZZQQX 9 at 2", "EUR 100 at 1.1")

        val records = held().records

        assertEquals(listOf("2024-03-05 bought 0.5 bitcoin for 30000.00 ~"), said(records))
        assertEquals(mapOf(bybit to setOf("BTC")), records.covered)
        assertEquals("No quote of what the records leave out", mapOf("bitcoin" to 60_000.0), records.quotes)
    }

    @Test fun aCoinWithoutAnyPriceIsLeftToItsBalanceAndItsDayIsTold() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "ETH 2")

        val before = held()

        assertTrue(before.records.same(HeldRecords.NONE))
        assertEquals(setOf<Pair<Leg, String>>(eth to "2024-03-05"), before.unpriced)

        assertTrue(ExchangeDayPrices.find(context, before.unpriced, Source(mapOf((eth to "2024-03-05") to 3_000.0))))
        val after = held()

        assertEquals(listOf("2024-03-05 bought 2 ethereum for 6000.00 ~"), said(after.records))
        assertEquals(mapOf(bybit to setOf("ETH")), after.records.covered)
        assertEquals("The exchange told no price of it", emptyMap<String, Double>(), after.records.quotes)
        assertEquals(emptySet<Pair<Leg, String>>(), after.unpriced)
    }

    @Test fun coinsThatLeftAreASaleNotedInTheAppsLanguage() {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        sees(bybit, at("2024-03-09"))

        assertEquals(
            listOf(
                "2024-03-05 bought 0.5 bitcoin for 30000.00 ~",
                "2024-03-09 sold 0.5 bitcoin for 30000.00 (Ушло с Bybit) ~",
            ),
            said(held().records),
        )

        AppLanguage.use(true)
        assertEquals("Left Bybit", held().records.operations.single().note)
    }

    @Test fun thePricesOfTheLastReadingCountWhatChangedSinceTheLastChangeSeen() {
        connect(binance)
        sees(binance, at("2024-03-05"), "BTC 1 at 60000")
        reads(binance, buy("BTC-USDT", at("2024-03-06"), 0.5, 62_000.0))
        // Half a coin was bought and half a coin moved out: the balances read the same, at another price.
        sees(binance, at("2024-03-08"), "BTC 1 at 70000")

        assertEquals(
            listOf(
                "2024-03-05 bought 1 bitcoin for 60000.00 ~",
                "2024-03-06 bought 0.5 bitcoin for 31000.00",
                "2024-03-06 bought 31000 tether for 31000.00 ~",
                "2024-03-06 sold 31000 tether for 31000.00 (Binance)",
                "2024-03-08 sold 0.5 bitcoin for 35000.00 (Ушло с Binance) ~",
            ),
            said(held().records),
        )
    }

    @Test fun aDisconnectedExchangeAddsNothing() {
        aPurchaseOnBinance()
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")

        Exchanges.disconnect(context, binance)

        assertEquals(listOf("2024-03-05 bought 0.5 bitcoin for 30000.00 ~"), said(held().records))
        assertEquals(setOf(bybit), held().records.covered.keys)
    }

    @Test fun twoWorkingsOutOfTheSameAreTheSameAndOfAChangeAreNot() {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        val first = held().records

        assertTrue(first.same(held().records))
        assertFalse(first.same(HeldRecords.NONE))

        sees(bybit, at("2024-03-06"), "BTC 0.5 at 61000")
        assertFalse("Another price of the last reading", first.same(held().records))
        val second = held().records
        sees(bybit, at("2024-03-07"), "BTC 0.6 at 61000")
        assertFalse(second.same(held().records))
    }
}
