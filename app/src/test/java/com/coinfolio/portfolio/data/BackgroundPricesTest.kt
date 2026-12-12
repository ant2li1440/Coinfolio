package com.coinfolio.portfolio.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The prices WorkManager's refresh takes for the widget and the daily summary, and when it tries again later. */
class BackgroundPricesTest {
    private val ids = setOf("bitcoin", "ethereum")

    /** A provider that records what it was asked and prices those of [prices] it was asked for, with [moves]. */
    private class Recording(val prices: Map<String, Double>, val moves: Map<String, Double> = emptyMap()) :
        PriceProvider {
        val asked = mutableListOf<Set<String>>()
        override fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot {
            asked += ids
            return CoinGeckoClient.MarketSnapshot(prices.filterKeys { it in ids }, emptyMap(), emptyMap(),
                emptyMap(), moves)
        }
    }

    private val down = PriceProvider { throw IOException("price proxy: HTTP 503") }

    /** {price, change} pairs as lists, which compare by value. */
    private fun plain(fresh: Map<String, DoubleArray>?) = fresh?.mapValues { it.value.toList() }

    @Test fun eachPriceComesWithItsMoveOrNoMove() {
        val main = Recording(mapOf("bitcoin" to 70000.0, "ethereum" to 2400.0), mapOf("bitcoin" to 25.0))
        val fallback = Recording(emptyMap())
        val got = BackgroundPrices.fetch(listOf(main, fallback), ids, true)
        assertFalse(got.retry)
        assertEquals(mapOf("bitcoin" to listOf(70000.0, 25.0), "ethereum" to listOf(2400.0, Double.NaN)),
            plain(got.fresh))
        assertEquals(listOf(ids), main.asked)
        assertTrue(fallback.asked.isEmpty())
    }

    @Test fun theExchangesPricingEveryCoinNeedNoSecondTry() {
        val exchange = Recording(mapOf("bitcoin" to 70100.0, "ethereum" to 2401.0))
        val got = BackgroundPrices.fetch(listOf(down, exchange), ids, true)
        assertFalse(got.retry)
        assertEquals(mapOf("bitcoin" to listOf(70100.0, Double.NaN), "ethereum" to listOf(2401.0, Double.NaN)),
            plain(got.fresh))
    }

    @Test fun theMainSourceFailedWithACoinLeftIsTriedAgainThenTakesWhatWasFound() {
        val exchange = Recording(mapOf("bitcoin" to 70100.0))
        val early = BackgroundPrices.fetch(listOf(down, exchange), ids, true)
        assertTrue(early.retry)
        assertNull(early.fresh)
        val last = BackgroundPrices.fetch(listOf(down, exchange), ids, false)
        assertFalse(last.retry)
        assertEquals(mapOf("bitcoin" to listOf(70100.0, Double.NaN)), plain(last.fresh))
    }

    @Test fun nothingFoundIsTriedAgainThenLeavesTheStoredPrices() {
        val failing = PriceProvider { throw IOException("HTTP 451") }
        val early = BackgroundPrices.fetch(listOf(down, failing, Recording(emptyMap())), ids, true)
        assertTrue(early.retry)
        val last = BackgroundPrices.fetch(listOf(down, failing, Recording(emptyMap())), ids, false)
        assertFalse(last.retry)
        assertNull(last.fresh)
    }

    @Test fun anErrorWithoutAMessageIsTriedAgainToo() {
        val silent = PriceProvider { throw IOException() }
        assertTrue(BackgroundPrices.fetch(listOf(silent, Recording(emptyMap())), ids, true).retry)
    }

    @Test fun aCoinTheMainSourceDoesNotKnowIsNoReasonToTryAgain() {
        val got = BackgroundPrices.fetch(listOf(Recording(mapOf("bitcoin" to 70000.0)), Recording(emptyMap())), ids,
            true)
        assertFalse(got.retry)
        assertEquals(mapOf("bitcoin" to listOf(70000.0, Double.NaN)), plain(got.fresh))
    }

    @Test fun noCoinsNothingToTryAgain() {
        val got = BackgroundPrices.fetch(listOf(Recording(emptyMap())), emptySet(), true)
        assertFalse(got.retry)
        assertEquals(emptyMap<String, List<Double>>(), plain(got.fresh))
    }
}
