package com.coinfolio.portfolio.ui.quotes

import android.content.Context
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.data.QuoteFetch
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.QuotesRepository
import java.io.IOException
import java.util.function.LongSupplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** When quotes are fetched, what a refresh leaves on screen and when the timer runs, without the activity. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QuotesViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val context: Context = RuntimeEnvironment.getApplication()
    private var now = 1_770_000_000_000L
    private val ids = setOf("bitcoin", "ethereum")

    /**
     * The main source prices [prices], or fails with [failure] as with a rate limit or no connection; an exchange
     * after it then prices [fallback] (none by default), as Coinbase, Binance and OKX do for the coins they list.
     */
    private class Fake(var prices: Map<String, Double>) : QuoteSources {
        var calls = 0
        var failure: String? = null
        var fallback: Map<String, Double> = emptyMap()
        var quotedAt: Map<String, Long> = emptyMap()
        override val providers = listOf(
            PriceProvider { ids ->
                calls++
                failure?.let { throw IOException(it) }
                val priced = prices.filterKeys { it in ids }
                val ranks = mapOf("bitcoin" to 1, "ethereum" to 2).filterKeys(priced::containsKey)
                CoinGeckoClient.MarketSnapshot(priced, ranks, priced.mapValues { PriceSource.COINGECKO },
                    quotedAt.filterKeys(priced::containsKey))
            },
            PriceProvider { ids ->
                val priced = fallback.filterKeys { it in ids }
                CoinGeckoClient.MarketSnapshot(priced, emptyMap(), priced.mapValues { PriceSource.BINANCE }, emptyMap())
            },
        )
        override fun fiatRates(): Map<String, Double> = mapOf("EUR" to .92)
    }

    /** A refresh the user asked for, taken as the app takes it; true when it changed the prices or ranks. */
    private fun TestScope.refreshed(coins: Set<String> = ids): Boolean {
        var changed = false
        assertTrue(model.refresh(true, coins, {}) { model.markIdle(); changed = model.apply(it) })
        runCurrent()
        return changed
    }

    private val sources = Fake(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0))
    private lateinit var repository: QuotesRepository
    private lateinit var model: QuotesViewModel

    @Before fun setUp() {
        AppLanguage.use(false) // the texts in Russian, the app's own language: a test application starts in en-US
        Dispatchers.setMain(dispatcher)
        context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit().clear().commit()
        repository = QuotesRepository(context, sources, dispatcher)
        // The fake clocks move only when a test moves them: elapsed time and the wall clock together.
        model = QuotesViewModel(repository, auto = true, minutes = 5,
            elapsed = LongSupplier { now - 1_769_000_000_000L }, wall = LongSupplier { now })
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun refreshFetchesOnceAndKeepsPricesUntilTheIntervalPasses() = runTest(dispatcher) {
        val answers = mutableListOf<QuoteFetch>()
        assertTrue(model.refresh(false, ids, {}) { answers += it; model.markIdle(); model.apply(it) })
        assertTrue(model.busy)
        assertFalse("A second request while busy is ignored", model.refresh(true, ids, {}) { answers += it })
        runCurrent()
        assertEquals(1, answers.size)
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), model.prices)
        assertEquals(mapOf("bitcoin" to 1, "ethereum" to 2), model.ranks)
        assertEquals(now, model.time)
        assertFalse(model.busy)
        assertNull(model.error)
        // Saved to the same device cache as before.
        assertEquals(68400.0, repository.loadCache()!!.prices["bitcoin"]!!, 0.0)

        now += 4 * 60_000L
        assertFalse("Within five minutes nothing is fetched", model.refresh(false, ids, {}) { answers += it })
        assertEquals(1, sources.calls)
        assertTrue("The user's tap always fetches", model.refresh(true, ids, {}) { answers += it; model.markIdle() })
        runCurrent()
        assertEquals(2, sources.calls)
        assertEquals("A new coin is fetched at once", true,
            model.refresh(false, ids + "solana", {}) { model.markIdle() })
    }

    @Test fun whereAndWhenEachPriceWasQuotedReachesTheScreenAndTheCache() = runTest(dispatcher) {
        val snapshot = CoinGeckoClient.MarketSnapshot(
            mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), emptyMap(),
            mapOf("bitcoin" to PriceSource.COINGECKO, "ethereum" to PriceSource.OKX), mapOf("bitcoin" to now - 90_000L),
        )
        model.apply(QuoteFetch(snapshot, null, null))
        assertEquals(snapshot.sources, model.sources)
        assertEquals(snapshot.quotedAt, model.quotedAt)
        assertEquals(snapshot.sources, repository.loadCache()!!.sources)

        // The next start shows them from the cache, until its first refresh.
        val next = QuotesViewModel(repository, auto = true, minutes = 5)
        next.loadCache({ true }) {}
        advanceUntilIdle()
        assertEquals(snapshot.sources, next.sources)
        assertEquals(snapshot.quotedAt, next.quotedAt)
        // A fixture's prices without sources leave none behind.
        next.replace(mapOf("bitcoin" to 1.0), emptyMap(), now)
        assertEquals(emptyMap<String, PriceSource>(), next.sources)
        assertEquals(emptyMap<String, Long>(), next.quotedAt)
        // Since when a price is kept is taken only for a coin with a price.
        next.replace(mapOf("bitcoin" to 1.0), emptyMap(), now, kept = mapOf("bitcoin" to 5L, "ethereum" to 6L))
        assertEquals(mapOf("bitcoin" to 5L), next.kept)
    }

    /**
     * The owner's «Нет полной оценки» after a pull to refresh: CoinGecko answers with its rate limit and the
     * exchanges after it price only the coins they list. The coins they left out keep the price they had.
     */
    @Test fun aCoinARefreshDidNotPriceKeepsThePriceItHadAndSinceWhen() = runTest(dispatcher) {
        sources.quotedAt = mapOf("bitcoin" to now - 30_000L)
        assertTrue(refreshed())
        val first = now
        assertEquals(emptyMap<String, Long>(), model.kept)

        now += 10 * 60_000L
        sources.failure = "CoinGecko ограничил частоту запросов. Повторите позже."
        sources.fallback = mapOf("bitcoin" to 69000.0)
        assertTrue(refreshed())
        assertEquals("the failure is still said", sources.failure, model.error?.said(context))
        assertEquals(mapOf("bitcoin" to 69000.0, "ethereum" to 3140.0), model.prices)
        assertEquals("ethereum's price is the one fetched ten minutes ago", mapOf("ethereum" to first), model.kept)
        assertEquals("the prices as a whole are of this refresh", now, model.time)
        assertEquals("no new ranks without the main source: both keep theirs",
            mapOf("bitcoin" to 1, "ethereum" to 2), model.ranks)
        assertEquals(mapOf("bitcoin" to PriceSource.BINANCE, "ethereum" to PriceSource.COINGECKO), model.sources)
        assertEquals("its source gave no quote time: the time it was fetched says how old it is",
            mapOf("ethereum" to first), model.quotedAt)
        // The device cache holds the same, so the next start shows the whole portfolio too.
        val cache = repository.loadCache()!!
        assertEquals(model.prices, cache.prices)
        assertEquals(model.kept, cache.kept)
        assertEquals(model.sources, cache.sources)
        assertEquals(now, cache.time)
        val next = QuotesViewModel(repository, auto = true, minutes = 5)
        next.loadCache({ true }) {}
        advanceUntilIdle()
        assertEquals(model.kept, next.kept)
        assertEquals(model.prices, next.prices)

        // Still not priced ten minutes later: the price is as old as it was, not as the refresh before.
        now += 10 * 60_000L
        assertFalse("nothing new", refreshed())
        assertEquals(mapOf("ethereum" to first), model.kept)
        assertEquals(mapOf("ethereum" to first), model.quotedAt)
        assertEquals(now, model.time)

        // The main source answers again: nothing is kept any more.
        now += 10 * 60_000L
        sources.failure = null
        sources.prices = mapOf("bitcoin" to 70000.0, "ethereum" to 3200.0)
        sources.quotedAt = emptyMap()
        assertTrue(refreshed())
        assertNull(model.error)
        assertEquals(sources.prices, model.prices)
        assertEquals(emptyMap<String, Long>(), model.kept)
        assertEquals(emptyMap<String, Long>(), model.quotedAt)
        assertEquals(emptyMap<String, Long>(), repository.loadCache()!!.kept)
    }

    @Test fun aKeptPriceKeepsTheQuoteTimeItsSourceGaveAndTheRankItHad() = runTest(dispatcher) {
        sources.quotedAt = mapOf("ethereum" to now - 45_000L)
        refreshed()
        val quoted = now - 45_000L
        now += 60 * 60_000L
        // The main source answers, without ethereum (it stopped listing it, say): a new rank only for bitcoin.
        sources.prices = mapOf("bitcoin" to 68000.0)
        sources.quotedAt = emptyMap()
        assertTrue(refreshed())
        assertNull("an answer without a coin is not a failure", model.error)
        assertEquals(mapOf("bitcoin" to 68000.0, "ethereum" to 3140.0), model.prices)
        assertEquals(mapOf("ethereum" to quoted), model.quotedAt)
        assertEquals(mapOf("bitcoin" to 1, "ethereum" to 2), model.ranks)
        assertEquals(mapOf("ethereum" to now - 60 * 60_000L), model.kept)
    }

    @Test fun aCoinNoLongerAskedForIsNotKept() = runTest(dispatcher) {
        refreshed()
        // Its last record was deleted: the refresh asks for bitcoin alone, and ethereum's price goes.
        assertTrue(refreshed(setOf("bitcoin")))
        assertEquals(mapOf("bitcoin" to 68400.0), model.prices)
        assertEquals(emptyMap<String, Long>(), model.kept)
        assertEquals(mapOf("bitcoin" to 1), model.ranks)
        assertEquals(mapOf("bitcoin" to 68400.0), repository.loadCache()!!.prices)
    }

    @Test fun aKeptPriceIsAskedForAgainAtTheNextStart() = runTest(dispatcher) {
        // A minute ago every coin was fresh: the next start waits for the interval.
        repository.saveCache(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), emptyMap(), now - 60_000L)
        model.loadCache({ true }) {}
        advanceUntilIdle()
        assertFalse(model.refresh(false, ids, {}) {})
        // A minute ago ethereum was not priced and kept an older price: it is asked for at once.
        val next = QuotesViewModel(repository, auto = true, minutes = 5,
            elapsed = LongSupplier { now - 1_769_000_000_000L }, wall = LongSupplier { now })
        repository.saveCache(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), emptyMap(), now - 60_000L,
            kept = mapOf("ethereum" to now - 3_600_000L))
        next.loadCache({ true }) {}
        advanceUntilIdle()
        assertEquals(mapOf("ethereum" to now - 3_600_000L), next.kept)
        assertTrue(next.refresh(false, ids, {}) { next.markIdle() })
        runCurrent()
    }

    @Test fun aRefreshThatFailsAltogetherKeepsEveryPriceAndItsTime() = runTest(dispatcher) {
        refreshed()
        val first = now
        now += 10 * 60_000L
        sources.failure = "Не удалось соединиться с CoinGecko. Проверьте интернет и повторите."
        assertFalse(refreshed())
        assertEquals(sources.failure, model.error?.said(context))
        assertEquals(mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0), model.prices)
        assertEquals("the prices are still those of the last refresh that gave any", first, model.time)
        assertEquals(emptyMap<String, Long>(), model.kept)
        assertEquals(first, repository.loadCache()!!.time)
    }

    @Test fun emptyAnswerKeepsThePricesAndSaysSo() = runTest(dispatcher) {
        model.replace(mapOf("bitcoin" to 60000.0), emptyMap(), now - 60 * 60_000L)
        sources.prices = emptyMap()
        var changed = true
        model.refresh(false, ids, {}) { model.markIdle(); changed = model.apply(it) }
        runCurrent()
        assertFalse(changed)
        assertEquals("Нет свежих котировок", model.error?.said(context))
        assertEquals(mapOf("bitcoin" to 60000.0), model.prices)
        assertEquals(now - 60 * 60_000L, model.time)
    }

    @Test fun timerRunsAfterTheIntervalOnlyWhenAutomatic() = runTest(dispatcher) {
        var ticks = 0
        model.refresh(false, ids, { ticks++ }) { model.markIdle(); model.apply(it) }
        runCurrent()
        advanceTimeBy(5 * 60_000L - 1)
        runCurrent()
        assertEquals(0, ticks)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, ticks)
        model.auto = false
        model.schedule(1000) { ticks++ }
        advanceUntilIdle()
        assertEquals("Without the automatic refresh no timer runs", 1, ticks)
        model.auto = true
        model.schedule(1000) { ticks++ }
        model.stopTimer()
        advanceUntilIdle()
        assertEquals("A stopped timer does not run", 1, ticks)
        model.tickSoon { ticks++ }
        runCurrent()
        assertEquals(2, ticks)
    }

    @Test fun cacheIsTakenOnlyBeforeAnyPricesAndDetachStopsTheRefresh() = runTest(dispatcher) {
        repository.saveCache(mapOf("bitcoin" to 61000.0), mapOf("bitcoin" to 1), 1_700_000_000_000L)
        var taken: Boolean? = null
        model.loadCache({ true }) { taken = it }
        assertTrue(model.cachePending)
        assertFalse("A refresh waits for the cache", model.refresh(true, ids, {}) {})
        advanceUntilIdle()
        assertEquals(true, taken)
        assertFalse(model.cachePending)
        assertEquals(mapOf("bitcoin" to 61000.0), model.prices)
        assertEquals(1_700_000_000_000L, model.time)
        model.loadCache({ true }) { taken = it }
        advanceUntilIdle()
        assertEquals("Prices already on screen stay", false, taken)

        var answered = false
        assertTrue(model.refresh(true, ids, {}) { answered = true })
        model.detach()
        advanceUntilIdle()
        assertFalse("A refresh of a closed activity never answers", answered)
        assertFalse(model.busy)
        assertTrue("The next activity starts from a clean slate", model.refresh(false, ids, {}) { answered = true })
        runCurrent()
        assertTrue(answered)
    }
}
