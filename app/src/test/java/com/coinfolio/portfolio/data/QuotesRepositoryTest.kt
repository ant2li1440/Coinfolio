package com.coinfolio.portfolio.data

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Quote refresh (CoinGecko, then exchanges) and the device cache, with fake sources. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QuotesRepositoryTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private class Fake(
        val markets: Map<String, Double>? = null,
        val ranks: Map<String, Int> = emptyMap(),
        val exchanges: Map<String, Double> = emptyMap(),
        val fiat: Map<String, Double>? = mapOf("EUR" to .92),
    ) : QuoteSources {
        val askedExchanges = mutableListOf<Set<String>>()
        override val providers = listOf(
            PriceProvider { ids ->
                val found = markets?.filterKeys { it in ids } ?: throw IOException("CoinGecko: 429")
                CoinGeckoClient.MarketSnapshot(found, ranks)
            },
            PriceProvider { ids ->
                askedExchanges += ids
                CoinGeckoClient.MarketSnapshot(exchanges.filterKeys { it in ids }, emptyMap())
            },
        )
        override fun fiatRates() = fiat ?: throw IOException("no rates")
    }

    private val ids = setOf("bitcoin", "ethereum", "obscure-token")

    @Test fun exchangesFillOnlyWhatCoinGeckoMissed() = runTest {
        val fake = Fake(markets = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), ranks = mapOf("bitcoin" to 1),
            exchanges = mapOf("obscure-token" to .05, "bitcoin" to 1.0))
        val r = QuotesRepository(context, fake, StandardTestDispatcher(testScheduler)).fetch(ids)
        assertEquals(listOf(setOf("obscure-token")), fake.askedExchanges)
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0, "obscure-token" to .05), r.snapshot!!.prices)
        assertEquals(mapOf("bitcoin" to 1), r.snapshot!!.ranks)
        assertNull(r.failure)
        assertEquals(mapOf("EUR" to .92), r.fiat)
    }

    @Test fun coinGeckoFailureIsForgivenOnlyWhenExchangesPriceEverything() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val sources = Fake(exchanges = mapOf("bitcoin" to 68000.0), fiat = null)
        val partial = QuotesRepository(context, sources, io).fetch(ids)
        assertEquals("CoinGecko: 429", partial.failure)
        assertEquals(mapOf("bitcoin" to 68000.0), partial.snapshot!!.prices)
        assertNull(partial.fiat)
        val all = QuotesRepository(context, Fake(exchanges = ids.associateWith { 1.0 }), io).fetch(ids)
        assertNull(all.failure)
        val none = QuotesRepository(context, Fake(), io).fetch(ids)
        assertNull(none.snapshot)
        assertEquals("CoinGecko: 429", none.failure)
    }

    @Test fun exchangesAreNotAskedWhenCoinGeckoPricedEveryCoin() = runTest {
        val fake = Fake(markets = ids.associateWith { 2.0 }, exchanges = ids.associateWith { 1.0 })
        val r = QuotesRepository(context, fake, StandardTestDispatcher(testScheduler)).fetch(ids)
        assertEquals(emptyList<Set<String>>(), fake.askedExchanges)
        assertEquals(ids.associateWith { 2.0 }, r.snapshot!!.prices)
        assertNull(r.failure)
    }

    @Test fun anAnswerWithoutPricesIsNotAFailure() = runTest {
        // CoinGecko answered but priced nothing, and no exchange had the coins: an empty refresh, which the
        // screen says as «no fresh quotes», not an error from a source.
        val r = QuotesRepository(context, Fake(markets = emptyMap()), StandardTestDispatcher(testScheduler)).fetch(ids)
        assertEquals(emptyMap<String, Double>(), r.snapshot!!.prices)
        assertNull(r.failure)
    }

    @Test fun anEmptyRatesAnswerKeepsTheSavedRates() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        assertNull(QuotesRepository(context, Fake(markets = emptyMap(), fiat = emptyMap()), io).fetch(ids).fiat)
    }

    @Test fun cacheKeepsItsFileKeyAndFormat() = runTest {
        val repository = QuotesRepository(context, Fake(), StandardTestDispatcher(testScheduler))
        repository.saveCache(mapOf("bitcoin" to 68400.5), mapOf("bitcoin" to 1), 1770000000000L)
        val raw = context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).getString("quotes", null)!!
        val json = org.json.JSONObject(raw)
        assertEquals(1770000000000L, json.getLong("time"))
        assertEquals(68400.5, json.getJSONObject("values").getDouble("bitcoin"), 0.0)
        assertEquals(1, json.getJSONObject("ranks").getInt("bitcoin"))
        assertEquals(QuoteCache(mapOf("bitcoin" to 68400.5), mapOf("bitcoin" to 1), 1770000000000L),
            repository.loadCache())
    }

    @Test fun cacheKeepsWhereAndWhenEachPriceWasQuoted() = runTest {
        val repository = QuotesRepository(context, Fake(), StandardTestDispatcher(testScheduler))
        val prices = mapOf("bitcoin" to 68400.5, "ethereum" to 3140.0)
        val sources = mapOf("bitcoin" to PriceSource.COINGECKO, "ethereum" to PriceSource.BINANCE)
        val quotedAt = mapOf("bitcoin" to 1_797_070_530_123L)
        repository.saveCache(prices, mapOf("bitcoin" to 1), 1_797_070_560_000L, sources, quotedAt)
        val raw = context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).getString("quotes", null)!!
        val json = org.json.JSONObject(raw)
        // The keys earlier versions read are as before; the two new ones are beside them.
        assertEquals(68400.5, json.getJSONObject("values").getDouble("bitcoin"), 0.0)
        assertEquals("binance", json.getJSONObject("sources").getString("ethereum"))
        assertEquals(1_797_070_530_123L, json.getJSONObject("quotedAt").getLong("bitcoin"))
        assertEquals(QuoteCache(prices, mapOf("bitcoin" to 1), 1_797_070_560_000L, sources, quotedAt),
            repository.loadCache())
    }

    @Test fun cacheKeepsSinceWhenAPriceARefreshDidNotGiveIsKept() = runTest {
        val repository = QuotesRepository(context, Fake(), StandardTestDispatcher(testScheduler))
        val prices = mapOf("bitcoin" to 68400.5, "tether" to 1.0)
        val kept = mapOf("tether" to 1_797_070_000_000L)
        repository.saveCache(prices, mapOf("bitcoin" to 1), 1_797_070_560_000L, kept = kept)
        val raw = context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).getString("quotes", null)!!
        val json = org.json.JSONObject(raw)
        // An earlier version reads the kept price as any other: under "values", as of "time".
        assertEquals(1.0, json.getJSONObject("values").getDouble("tether"), 0.0)
        assertEquals(1_797_070_560_000L, json.getLong("time"))
        assertEquals(1_797_070_000_000L, json.getJSONObject("kept").getLong("tether"))
        assertEquals(QuoteCache(prices, mapOf("bitcoin" to 1), 1_797_070_560_000L, kept = kept),
            repository.loadCache())
        // A time that is not a whole positive number of ms, or one for a coin without a price, is left out.
        val cleaned = QuotesRepository.parseCache("""{"time":5,"values":{"bitcoin":68400,"tether":1,"solana":152},
            "kept":{"tether":1797070000000,"solana":-1,"bitcoin":"1797070000000","toncoin":1797070000000}}""")!!
        assertEquals(kept, cleaned.kept)
    }

    @Test fun aSourceOrQuoteTimeThatCannotBeTrustedIsDropped() {
        val cache = QuotesRepository.parseCache("""{"time":5,"values":{"bitcoin":68400,"ethereum":3140,"solana":152,
            "tron":0.25,"dogecoin":0.4},"sources":{"bitcoin":"coingecko","ethereum":"kraken","solana":7,
            "BAD ID":"okx","toncoin":"okx","dogecoin":"okx"},"quotedAt":{"bitcoin":1797070530123,"ethereum":-1,
            "solana":1797070530.5,"tron":"1797070530123","dogecoin":1e300,"toncoin":1797070530123}}""")!!
        // An unknown or misspelt source, a time that is not a whole positive number of ms, and either for a
        // coin without a price are left out; the prices themselves stay.
        assertEquals(5, cache.prices.size)
        assertEquals(mapOf("bitcoin" to PriceSource.COINGECKO, "dogecoin" to PriceSource.OKX), cache.sources)
        assertEquals(mapOf("bitcoin" to 1_797_070_530_123L), cache.quotedAt)
    }

    @Test fun cacheFromEarlierVersionsIsReadAndCleaned() {
        // Written by 3.x MainActivity: invalid ids, prices and ranks are dropped, not fatal.
        val cache = QuotesRepository.parseCache("""{"time":5,"values":{"bitcoin":68400,"BAD ID":1,"eth":-3,
            "solana":"152"},"ranks":{"bitcoin":1,"ethereum":2.5,"solana":0}}""")!!
        assertEquals(mapOf("bitcoin" to 68400.0), cache.prices)
        assertEquals(mapOf("bitcoin" to 1), cache.ranks)
        assertEquals(5L, cache.time)
        // Earlier versions did not say where a price came from: no source, no quote time.
        assertEquals(emptyMap<String, PriceSource>(), cache.sources)
        assertEquals(emptyMap<String, Long>(), cache.quotedAt)
        assertEquals("earlier versions kept no price a refresh did not give", emptyMap<String, Long>(), cache.kept)
        assertNull(QuotesRepository.parseCache("not json"))
        assertEquals(QuoteCache(emptyMap(), emptyMap(), 0), QuotesRepository.parseCache("{}"))
    }
}
