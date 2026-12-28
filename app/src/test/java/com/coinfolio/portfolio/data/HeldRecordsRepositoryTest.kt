package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.util.function.Consumer
import java.util.function.Supplier
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the exchanges add to the open portfolio, as it is kept up to date: worked out when asked, again after each
 * change, with the prices it lacked looked up after, and never in a circle.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HeldRecordsRepositoryTest : ExchangeBooksHeldStories() {
    private val bybit = Exchanges.BYBIT
    private var open: HeldRecordsRepository.Open? = HeldRecordsRepository.Open(null, emptyList())

    /** Each working-out told, as the records say it. */
    private val told = ArrayList<List<String>>()

    private fun TestScope.watching(finder: ExchangeDayPrices.Finder = Source()): HeldRecordsRepository {
        val repository = HeldRecordsRepository(context, finder, StandardTestDispatcher(testScheduler))
        backgroundScope.launch { repository.held { open }.collect { told += said(it) } }
        runCurrent()
        return repository
    }

    private val halfACoin = listOf("2024-03-05 bought 0.5 bitcoin for 30000.00 ~")

    @Test fun whatIsAddedIsToldAtOnceAndAfterEachChange() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")

        watching()
        assertEquals(listOf(halfACoin), told)

        sees(bybit, at("2024-03-07"), "BTC 0.75 at 64000")
        runCurrent()

        assertEquals(2, told.size)
        assertEquals(halfACoin + "2024-03-07 bought 0.25 bitcoin for 16000.00 ~", told.last())
    }

    @Test fun aChangeOfTheOpenPortfolioIsToldWhenTheRepositoryIsAskedAgain() = runTest {
        connect(bybit, "second")
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")

        val repository = watching()
        assertEquals(listOf(emptyList<String>()), told)

        open = HeldRecordsRepository.Open("second", emptyList())
        runCurrent()
        assertEquals("Not until it is asked", 1, told.size)

        repository.again()
        runCurrent()
        assertEquals(listOf(emptyList(), halfACoin), told)
    }

    @Test fun theCoinsKeptInThePortfolioSayWhatATickerIs() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        val own = listOf(Portfolio.Asset("wrapped-thing", "btc", "A coin called BTC", "W"))
        open = HeldRecordsRepository.Open(null, own)

        watching()

        assertEquals(listOf(listOf("2024-03-05 bought 0.5 wrapped-thing for 30000.00 ~")), told)
    }

    @Test fun aWorkingOutThatFailsAddsNothingAndStopsNothing() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        var failing = true
        val books = HeldRecordsRepository.Books { c, open ->
            check(!failing) { "What is kept cannot be read" }
            ExchangeBooks.held(c, open.book, open.own)
        }
        val repository = HeldRecordsRepository(context, Source(), StandardTestDispatcher(testScheduler), books = books)
        backgroundScope.launch { repository.held { open }.collect { told += said(it) } }
        runCurrent()
        assertEquals(listOf(emptyList<String>()), told)

        failing = false
        repository.again()
        runCurrent()
        assertEquals("The next working-out is told as ever", halfACoin, told.last())
    }

    /** Most portfolios: no file is read for them, and no thread is asked to. */
    @Test fun withNoExchangeCountedInThePortfolioNothingLeavesTheMainThread() = runTest {
        connect(bybit, "second")
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        val nowhere = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = error("Left the main thread")
        }
        val got = ArrayList<HeldRecords>()

        val repository = HeldRecordsRepository(context, Source(), nowhere)
        backgroundScope.launch { repository.held { open }.collect { got += it } }
        runCurrent()

        assertSame(HeldRecords.NONE, got.single())
    }

    @Test fun withNoPortfolioOpenNothingIsAdded() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        open = null
        val got = ArrayList<HeldRecords>()
        val repository = HeldRecordsRepository(context, Source(), StandardTestDispatcher(testScheduler))

        backgroundScope.launch { repository.held { open }.collect { got += it } }
        runCurrent()

        assertSame(HeldRecords.NONE, got.single())
    }

    @Test fun pricesItLackedAreLookedUpAndItIsWorkedOutAgain() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "ETH 2")
        val source = Source(mapOf((eth to "2024-03-05") to 3_000.0))

        watching(source)

        assertEquals(listOf(emptyList(), listOf("2024-03-05 bought 2 ethereum for 6000.00 ~")), told)
        assertEquals(listOf(setOf<Pair<Leg, String>>(eth to "2024-03-05")), source.asked)
    }

    @Test fun aPriceNoSourceHasIsAskedForOnceAndNotInACircle() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "ETH 2")
        val source = Source()

        watching(source)
        sees(bybit, at("2024-03-05", 18), "ETH 2")
        runCurrent()

        assertEquals("Worked out at first and after the reading of balances", 2, told.size)
        assertEquals("The price of that day was asked for a moment ago", 1, source.asked.size)

        sees(bybit, at("2024-03-06"), "ETH 2")
        runCurrent()
        assertEquals("Another day is another price", setOf<Pair<Leg, String>>(eth to "2024-03-06"), source.asked.last())
    }

    @Test fun aSourceThatCannotBeReachedLeavesWhatWasWorkedOut() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000", "ETH 2")

        watching { throw IOException("no network") }

        assertEquals(listOf(halfACoin), told)
    }

    @Test fun aChangeOvertakesALookingUpOfPrices() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "ETH 2")
        val never = CompletableDeferred<DayPrices>()
        var asked = 0

        watching {
            asked++
            never.await()
        }
        assertEquals(1, told.size)

        sees(bybit, at("2024-03-06"), "ETH 2", "BTC 0.5 at 60000")
        runCurrent()

        assertEquals("Told without waiting for the prices", listOf("2024-03-06 bought 0.5 bitcoin for 30000.00 ~"),
            told.last())
        assertEquals("The looking-up was dropped and begun again", 2, asked)
    }

    @Test fun aListenerInAScopeIsToldUntilTheScopeEnds() = runTest {
        connect(bybit)
        sees(bybit, at("2024-03-05"), "BTC 0.5 at 60000")
        val repository = HeldRecordsRepository(context, Source(), StandardTestDispatcher(testScheduler))
        val got = ArrayList<HeldRecords>()

        val job = repository.heldIn(backgroundScope, Supplier { open }, Consumer { got += it })
        runCurrent()
        assertEquals(listOf(halfACoin), got.map(::said))

        job.cancel()
        sees(bybit, at("2024-03-07"), "BTC 0.75 at 64000")
        runCurrent()
        assertEquals(1, got.size)
    }
}
