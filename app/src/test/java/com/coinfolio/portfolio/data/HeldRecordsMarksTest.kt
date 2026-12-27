package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the records worked out of the exchanges' histories say of themselves: the exchange each is from, and which
 * are the app's estimates. On the phone of the story: a Binance whose history tells of half a bitcoin bought for
 * USDT that were there when the app first saw it, and a Bybit, read for its balances alone, with two ether.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HeldRecordsMarksTest : ExchangeBooksHeldStories() {
    private fun theStory(): HeldRecords {
        connect(Exchanges.BINANCE)
        connect(Exchanges.BYBIT)
        sees(Exchanges.BINANCE, at("2024-01-01"), "USDT 40000 at 1")
        reads(Exchanges.BINANCE, buy("BTC-USDT", at("2024-02-01"), 0.5, 60_000.0))
        sees(Exchanges.BINANCE, at("2024-03-01"), "BTC 0.5 at 62000", "USDT 10000 at 1")
        sees(Exchanges.BYBIT, at("2024-03-01"), "ETH 2 at 3000")
        return held().records
    }

    @Test fun eachRecordSaysTheExchangeItIsFrom() {
        val records = theStory()

        assertEquals(
            listOf(
                "2024-01-01 bought 40000 tether for 40000.00 ~",
                "2024-02-01 bought 0.5 bitcoin for 30000.00",
                "2024-02-01 sold 30000 tether for 30000.00 (Binance)",
                "2024-03-01 bought 2 ethereum for 6000.00 ~",
            ),
            said(records),
        )
        val from = records.purchases.associate { it.coin to records.source(it.id) }
        assertEquals(mapOf("tether" to "binance", "bitcoin" to "binance", "ethereum" to "bybit"), from)
        assertEquals(listOf("binance"), records.operations.map { records.source(it.id) })
        assertNull("A record that is none of theirs", records.source("own"))
    }

    @Test fun anEstimateIsKnownByItsRecordAndByItsCoin() {
        val records = theStory()

        val bought = records.purchases.associate { it.coin to records.estimate(it.id) }
        assertEquals(mapOf("tether" to true, "bitcoin" to false, "ethereum" to true), bought)
        assertTrue(records.estimates("tether"))
        assertTrue(records.estimates("ethereum"))
        assertFalse("Bought by a trade the exchange told", records.estimates("bitcoin"))
        assertFalse(records.estimates("solana"))
    }

    /** A coin whose only estimate is of what left: half of the ether is gone from Bybit when it is read again. */
    @Test fun aCoinThatLeftWithoutATradeHasAnEstimateToo() {
        val sale = Portfolio.BalanceOperation.sale("gone", "solana", 1.0, 100.0, 100.0, "2024-03-01", "")
        val bought = Portfolio.Purchase("trade", "solana", 2.0, 90.0, "2024-02-01", 180.0)

        val records = HeldRecords(listOf(bought), listOf(sale), setOf("gone"))

        assertTrue(records.estimates("solana"))
        assertFalse(records.estimate("trade"))
        assertTrue(records.estimate("gone"))
    }
}
