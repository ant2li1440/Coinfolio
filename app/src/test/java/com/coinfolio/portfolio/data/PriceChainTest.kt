package com.coinfolio.portfolio.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The order price providers are asked in, and what each one's answer or error leaves in the refresh. */
class PriceChainTest {
    private val ids = setOf("bitcoin", "ethereum", "obscure-token")

    /** A provider that records what it was asked and prices those of [prices] it was asked for. */
    private class Recording(val prices: Map<String, Double>, val ranks: Map<String, Int> = emptyMap()) : PriceProvider {
        val asked = mutableListOf<Set<String>>()
        override fun quotes(ids: Set<String>): CoinGeckoClient.MarketSnapshot {
            asked += ids
            return CoinGeckoClient.MarketSnapshot(prices.filterKeys { it in ids }, ranks)
        }
    }

    private val down = PriceProvider { throw IOException("CoinGecko: 429") }

    @Test fun eachProviderIsAskedOnlyForTheCoinsStillWithoutAPrice() {
        val main = Recording(mapOf("bitcoin" to 68400.0))
        val first = Recording(mapOf("ethereum" to 3140.0))
        val second = Recording(mapOf("obscure-token" to .05))
        val answer = PriceChain.ask(listOf(main, first, second), ids)
        assertEquals(listOf(ids), main.asked)
        assertEquals(listOf(setOf("ethereum", "obscure-token")), first.asked)
        assertEquals(listOf(setOf("obscure-token")), second.asked)
        assertEquals(
            mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0, "obscure-token" to .05),
            answer.snapshot!!.prices,
        )
        assertNull(answer.failure)
    }

    @Test fun noFallbackIsAskedOnceEveryCoinHasAPrice() {
        val fallback = Recording(ids.associateWith { 1.0 })
        val answer = PriceChain.ask(listOf(Recording(ids.associateWith { 2.0 }), fallback), ids)
        assertEquals(emptyList<Set<String>>(), fallback.asked)
        assertEquals(ids.associateWith { 2.0 }, answer.snapshot!!.prices)
    }

    @Test fun theMainErrorStandsUnlessTheFallbacksPricedEveryCoin() {
        val partial = PriceChain.ask(listOf(down, Recording(mapOf("bitcoin" to 68000.0))), ids)
        assertEquals("CoinGecko: 429", partial.failure)
        assertEquals(mapOf("bitcoin" to 68000.0), partial.snapshot!!.prices)
        val all = PriceChain.ask(listOf(down, Recording(ids.associateWith { 1.0 })), ids)
        assertNull(all.failure)
        assertEquals(ids.associateWith { 1.0 }, all.snapshot!!.prices)
    }

    @Test fun aFallbackThatFailsOrPricesNothingLeavesNoTrace() {
        val failing = PriceProvider { throw IOException("HTTP 451") }
        val answer = PriceChain.ask(listOf(down, failing, Recording(emptyMap())), ids)
        assertNull(answer.snapshot)
        assertEquals("CoinGecko: 429", answer.failure)
        // After a fallback that failed, the next one is still asked for the same coins.
        val next = Recording(mapOf("ethereum" to 3140.0))
        val after = PriceChain.ask(listOf(Recording(mapOf("bitcoin" to 1.0)), failing, next), ids)
        assertEquals(listOf(setOf("ethereum", "obscure-token")), next.asked)
        assertEquals(mapOf("bitcoin" to 1.0, "ethereum" to 3140.0), after.snapshot!!.prices)
    }

    @Test fun theMainAnswerCountsEvenWhenItPricedNothing() {
        // The screen says «no fresh quotes» for this, not an error from a source.
        val answer = PriceChain.ask(listOf(Recording(emptyMap()), Recording(emptyMap())), ids)
        assertEquals(emptyMap<String, Double>(), answer.snapshot!!.prices)
        assertNull(answer.failure)
    }

    @Test fun ranksComeFromTheMainSourceAndAFallbackGivesOnlyWhatItWasAskedFor() {
        val main = Recording(mapOf("bitcoin" to 68400.0), ranks = mapOf("bitcoin" to 1))
        val pushy = PriceProvider {
            CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 1.0, "ethereum" to 3140.0), mapOf("ethereum" to 2))
        }
        val answer = PriceChain.ask(listOf(main, pushy), ids)
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), answer.snapshot!!.prices)
        assertEquals(mapOf("bitcoin" to 1), answer.snapshot!!.ranks)
    }

    @Test fun eachPriceKeepsTheSourceAndTimeOfTheProviderThatGaveIt() {
        val main = PriceProvider { asked ->
            CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 68400.0).filterKeys { it in asked }, emptyMap(),
                mapOf("bitcoin" to PriceSource.COINGECKO), mapOf("bitcoin" to 1_000L))
        }
        val exchange = PriceProvider {
            // Bitcoin was not asked for: neither its price nor its source or time is taken.
            val prices = mapOf("bitcoin" to 1.0, "ethereum" to 3140.0, "obscure-token" to .05)
            CoinGeckoClient.MarketSnapshot(prices, emptyMap(), prices.mapValues { PriceSource.OKX },
                mapOf("bitcoin" to 9L, "ethereum" to 2_000L))
        }
        val snapshot = PriceChain.ask(listOf(main, exchange), ids).snapshot!!
        val okx = PriceSource.OKX
        assertEquals(
            mapOf("bitcoin" to PriceSource.COINGECKO, "ethereum" to okx, "obscure-token" to okx),
            snapshot.sources,
        )
        // A provider that gave no time for a price leaves that price's time unknown.
        assertEquals(mapOf("bitcoin" to 1_000L, "ethereum" to 2_000L), snapshot.quotedAt)
    }

    @Test fun aSourceOrTimeOfACoinWithoutAPriceIsDropped() {
        val snapshot = CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 1.0), emptyMap(),
            mapOf("ethereum" to PriceSource.OKX), mapOf("ethereum" to 5L))
        assertEquals(emptyMap<String, PriceSource>(), snapshot.sources)
        assertEquals(emptyMap<String, Long>(), snapshot.quotedAt)
        val old = CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 1.0), emptyMap())
        assertEquals(emptyMap<String, PriceSource>(), old.sources)
        assertEquals(emptyMap<String, Long>(), old.quotedAt)
    }

    @Test fun eachPriceKeepsTheMoveOfTheProviderThatGaveIt() {
        val main = PriceProvider { asked ->
            // Its move of ethereum, which it did not price, is no move of the price another source gives.
            CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 68400.0).filterKeys { it in asked }, emptyMap(),
                emptyMap(), emptyMap(), mapOf("bitcoin" to 2.5, "ethereum" to 40.0))
        }
        val exchange = PriceProvider {
            val prices = mapOf("bitcoin" to 1.0, "ethereum" to 3140.0, "obscure-token" to .05)
            CoinGeckoClient.MarketSnapshot(prices, emptyMap(), emptyMap(), emptyMap(),
                mapOf("bitcoin" to 99.0, "ethereum" to -1.5))
        }
        val snapshot = PriceChain.ask(listOf(main, exchange), ids).snapshot!!
        assertEquals(mapOf("bitcoin" to 2.5, "ethereum" to -1.5), snapshot.changes)
    }

    @Test fun howManyCirculateIsTheMainSourcesWord() {
        fun told(supplies: Map<String, Double>) = PriceProvider {
            CoinGeckoClient.MarketSnapshot(mapOf("bitcoin" to 1.0), emptyMap(), emptyMap(), emptyMap(), emptyMap(),
                supplies)
        }
        val main = told(mapOf("bitcoin" to 19.99e6, "ethereum" to 120e6))
        val snapshot = PriceChain.ask(listOf(main, told(mapOf("obscure-token" to 5.0))), ids).snapshot!!
        assertEquals(mapOf("bitcoin" to 19.99e6, "ethereum" to 120e6), snapshot.supplies)
        assertEquals(emptyMap<String, Double>(), PriceChain.ask(listOf(down, main), ids).snapshot!!.supplies)
    }

    @Test fun aMoveOfACoinWithoutAPriceOrThatIsNoNumberIsDropped() {
        val prices = mapOf("bitcoin" to 1.0, "ethereum" to 2.0, "solana" to 3.0, "tron" to 4.0)
        val moves = mapOf("bitcoin" to Double.NaN, "ethereum" to Double.POSITIVE_INFINITY,
            "solana" to Double.NEGATIVE_INFINITY, "tron" to -3.25, "dogecoin" to 7.0)
        val snapshot = CoinGeckoClient.MarketSnapshot(prices, emptyMap(), emptyMap(), emptyMap(), moves)
        assertEquals(mapOf("tron" to -3.25), snapshot.changes)
        // Without moves, none: not even the moves CoinGecko gave the app earlier (an exchange's price has none).
        CoinGeckoClient.CHANGE_24H["tron"] = 5.0
        try {
            val old = CoinGeckoClient.MarketSnapshot(prices, emptyMap(), emptyMap(), emptyMap())
            assertEquals(emptyMap<String, Double>(), old.changes)
        } finally {
            CoinGeckoClient.CHANGE_24H.remove("tron")
        }
    }

    @Test fun withoutCoinsOrProvidersNothingIsForgivenOrFound() {
        assertEquals("CoinGecko: 429", PriceChain.ask(listOf(down), emptySet()).failure)
        assertEquals(PriceChain.Answer(null, null), PriceChain.ask(emptyList(), ids))
    }
}
