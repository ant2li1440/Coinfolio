package com.coinfolio.portfolio.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the exchanges add to a portfolio once the user has corrected an estimate ([ExchangeCorrections]), from what
 * the phone keeps. On the phone of the story: a Binance whose history tells of half a bitcoin bought for USDT that
 * were there when the app first saw it, and a Bybit, read for its balances alone, with two ether.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeBooksCorrectedTest : ExchangeBooksHeldStories() {
    private val binance = Exchanges.BINANCE
    private val bybit = Exchanges.BYBIT

    private fun theStory(): HeldRecords {
        connect(binance)
        connect(bybit)
        sees(binance, at("2024-01-01"), "USDT 40000 at 1")
        reads(binance, buy("BTC-USDT", at("2024-02-01"), 0.5, 60_000.0))
        sees(binance, at("2024-03-01"), "BTC 0.5 at 62000", "USDT 10000 at 1")
        sees(bybit, at("2024-03-01"), "ETH 2 at 3000")
        return held().records
    }

    private val tether = "2024-01-01 bought 40000 tether for 40000.00 ~"
    private val trade = listOf(
        "2024-02-01 bought 0.5 bitcoin for 30000.00",
        "2024-02-01 sold 30000 tether for 30000.00 (Binance)",
    )
    private val ether = "2024-03-01 bought 2 ethereum for 6000.00 ~"
    private val etherEarlier = "2023-05-10 bought 2 ethereum for 3600.00"

    private fun idOf(records: HeldRecords, coin: String) = records.purchases.single { it.coin == coin }.id

    @Test fun anEstimateCorrectedIsCountedAsTheUserSays() {
        val before = theStory()
        assertEquals(listOf(tether) + trade + ether, said(before))
        val id = idOf(before, "ethereum")

        assertTrue(ExchangeCorrections.keep(context, bybit, id, Correction(1_800.0, "2023-05-10")))
        val after = held().records

        assertEquals(listOf(etherEarlier, tether) + trade, said(after))
        assertFalse(after.same(before))
        assertEquals("What the estimate was", Estimate("2024-03-01", 3_000.0), after.was(id))
        assertFalse("No estimate any more", after.estimate(id))
        assertFalse(after.estimates("ethereum"))
        assertEquals("It is Bybit's still", bybit, after.source(id))
        assertEquals("Covered as before", before.covered, after.covered)
        assertEquals(before.quotes, after.quotes)
    }

    @Test fun theOtherEstimatesStayTheApps() {
        val before = theStory()
        ExchangeCorrections.keep(context, bybit, idOf(before, "ethereum"), Correction(1_800.0))

        val after = held().records

        val usdt = idOf(before, "tether")
        assertTrue(after.estimate(usdt))
        assertTrue(after.estimates("tether"))
        assertNull("Not corrected", after.was(usdt))
        assertNull("A record of a trade", after.was(idOf(before, "bitcoin")))
        assertNull("A record that is none of theirs", after.was("own"))
        assertEquals(setOf(idOf(before, "ethereum")), after.corrected.keys)
    }

    @Test fun estimatesOfTwoExchangesAreCorrectedEachWithItsOwn() {
        val before = theStory()
        ExchangeCorrections.keep(context, bybit, idOf(before, "ethereum"), Correction(1_800.0, "2023-05-10"))
        ExchangeCorrections.keep(context, binance, idOf(before, "tether"), Correction(0.98, "2023-12-01"))

        val after = held().records

        assertEquals(listOf(etherEarlier, "2023-12-01 bought 40000 tether for 39200.00") + trade, said(after))
        assertEquals(
            mapOf(
                idOf(before, "ethereum") to Estimate("2024-03-01", 3_000.0),
                idOf(before, "tether") to Estimate("2024-01-01", 1.0),
            ),
            after.corrected,
        )
        assertEquals(emptySet<String>(), after.estimated)
    }

    @Test fun aCorrectionKeptForAnotherExchangeIsNotThisOnes() {
        val before = theStory()

        ExchangeCorrections.keep(context, binance, idOf(before, "ethereum"), Correction(1_800.0))

        assertTrue(held().records.same(before))
        assertEquals(emptyMap<String, Estimate>(), held().records.corrected)
    }

    @Test fun aCorrectionDroppedGivesTheEstimateBack() {
        val before = theStory()
        val id = idOf(before, "ethereum")
        ExchangeCorrections.keep(context, bybit, id, Correction(1_800.0, "2023-05-10"))

        assertTrue(ExchangeCorrections.drop(context, bybit, id))
        val after = held().records

        assertTrue(after.same(before))
        assertTrue(after.estimate(id))
        assertNull(after.was(id))
    }

    @Test fun anExchangeConnectedAgainStartsWithoutTheCorrectionsItHad() {
        val before = theStory()
        val id = idOf(before, "ethereum")
        ExchangeCorrections.keep(context, bybit, id, Correction(1_800.0, "2023-05-10"))

        Exchanges.disconnect(context, bybit)
        connect(bybit)
        sees(bybit, at("2024-03-01"), "ETH 2 at 3000")
        val after = held().records

        assertEquals("The same estimate under the same id", id, idOf(after, "ethereum"))
        assertEquals(listOf(tether) + trade + ether, said(after))
        assertTrue(after.estimate(id))
    }

    @Test fun aCorrectionIsWorkedInAsSoonAsItIsKeptOrDropped() = runTest {
        val id = idOf(theStory(), "ethereum")
        val told = ArrayList<List<String>>()
        val repository = HeldRecordsRepository(context, Source(), StandardTestDispatcher(testScheduler))
        backgroundScope.launch {
            repository.held { HeldRecordsRepository.Open(null, emptyList()) }.collect { told += said(it) }
        }
        runCurrent()
        assertEquals(listOf(listOf(tether) + trade + ether), told)

        ExchangeCorrections.keep(context, bybit, id, Correction(1_800.0, "2023-05-10"))
        runCurrent()
        assertEquals(2, told.size)
        assertEquals(listOf(etherEarlier, tether) + trade, told.last())

        ExchangeCorrections.drop(context, bybit, id)
        runCurrent()
        assertEquals(3, told.size)
        assertEquals(listOf(tether) + trade + ether, told.last())
    }
}
