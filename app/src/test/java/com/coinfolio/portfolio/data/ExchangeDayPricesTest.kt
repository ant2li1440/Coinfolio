package com.coinfolio.portfolio.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The prices of past days found for exchanges' records, as they are looked up and kept on the phone: each is asked
 * for once, what no source has is left alone for six hours, and a source that cannot be reached loses nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeDayPricesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val btc = Leg.Coin("bitcoin", "BTC")
    private val sol = Leg.Coin("solana", "SOL")
    private val day = "2024-03-05"
    private val hour = 3_600_000L
    private var now = 1_700_000_000_000

    /** A source that has [prices], and remembers what it was asked for. */
    private inner class Source(private val prices: Map<Pair<Leg, String>, Double>) : ExchangeDayPrices.Finder {
        val asked = ArrayList<Set<Pair<Leg, String>>>()

        override suspend fun find(needed: Set<Pair<Leg, String>>): DayPrices {
            asked += needed
            return DayPrices { leg, date -> prices[leg to date] }
        }
    }

    private val file get() = File(context.filesDir, "exchange-history/day-prices.json")

    @Before fun setUp() {
        ExchangeDayPrices.clock = { now }
    }

    @After fun tearDown() {
        ExchangeDayPrices.clock = System::currentTimeMillis
        file.delete()
    }

    @Test fun aPriceFoundIsKeptAndNotAskedForAgain() = runTest {
        val source = Source(mapOf((btc to day) to 64_000.0))

        assertTrue(ExchangeDayPrices.find(context, setOf(btc to day), source))
        assertFalse(ExchangeDayPrices.find(context, setOf(btc to day), source))

        assertEquals(64_000.0, ExchangeDayPrices.book(context).usd(btc, day)!!, 0.0)
        assertEquals(listOf(setOf<Pair<Leg, String>>(btc to day)), source.asked)
    }

    @Test fun onlyWhatIsNotKnownYetIsAskedFor() = runTest {
        val source = Source(mapOf((btc to day) to 64_000.0, (sol to day) to 150.0))
        ExchangeDayPrices.find(context, setOf(btc to day), source)

        assertTrue(ExchangeDayPrices.find(context, setOf(btc to day, sol to day), source))

        assertEquals(setOf<Pair<Leg, String>>(sol to day), source.asked.last())
        assertEquals(150.0, ExchangeDayPrices.book(context).usd(sol, day)!!, 0.0)
    }

    @Test fun aPriceNoSourceHasIsAskedForAgainAfterSixHours() = runTest {
        val source = Source(emptyMap())

        assertFalse(ExchangeDayPrices.find(context, setOf(sol to day), source))
        now += 6 * hour - 1
        assertFalse(ExchangeDayPrices.find(context, setOf(sol to day), source))
        assertEquals("Not asked for again yet", 1, source.asked.size)

        now += 1
        assertFalse(ExchangeDayPrices.find(context, setOf(sol to day), source))
        assertEquals(2, source.asked.size)
        assertNull(ExchangeDayPrices.book(context).usd(sol, day))
    }

    @Test fun aSourceThatCannotBeReachedLosesNothingAndIsAskedAgainTheNextTime() = runTest {
        ExchangeDayPrices.find(context, setOf(btc to day), Source(mapOf((btc to day) to 64_000.0)))
        val down = ExchangeDayPrices.Finder { throw IOException("no network") }

        assertFalse(ExchangeDayPrices.find(context, setOf(sol to day), down))

        assertEquals(64_000.0, ExchangeDayPrices.book(context).usd(btc, day)!!, 0.0)
        assertNull(ExchangeDayPrices.book(context).usd(sol, day))
        val back = Source(mapOf((sol to day) to 150.0))
        assertTrue("Without waiting six hours", ExchangeDayPrices.find(context, setOf(sol to day), back))
        assertEquals(150.0, ExchangeDayPrices.book(context).usd(sol, day)!!, 0.0)
    }

    @Test fun anAskingInterruptedHalfWayKeepsNothingOfWhatItBroughtBack() = runTest {
        var asked = 0
        val job = launch {
            ExchangeDayPrices.find(context, setOf(btc to day, sol to day)) { _ ->
                asked++
                // The caller is cancelled while the source is asked: it answers with what it had got by then.
                coroutineContext.cancel()
                DayPrices { leg, _ -> if (leg == btc) 64_000.0 else null }
            }
        }
        job.join()

        assertEquals(1, asked)
        assertTrue(job.isCancelled)
        assertFalse("Neither the price nor that the other was asked for", file.exists())
    }

    @Test fun aLookingUpThatIsCancelledKeepsNothing() = runTest {
        val cancelled = ExchangeDayPrices.Finder { throw CancellationException("left the page") }

        try {
            ExchangeDayPrices.find(context, setOf(sol to day), cancelled)
            fail("The cancellation goes on to the caller")
        } catch (expected: CancellationException) {
            // As a cancelled coroutine must.
        }

        assertFalse("Not marked as asked for", file.exists())
        assertTrue(ExchangeDayPrices.find(context, setOf(sol to day), Source(mapOf((sol to day) to 150.0))))
    }

    @Test fun theBookIsAFileBesideTheHistoriesThatNoExchangeIsCalled() = runTest {
        ExchangeDayPrices.find(context, setOf(btc to day), Source(mapOf((btc to day) to 64_000.0)))

        assertTrue(file.exists())
        assertFalse(file.name in Exchanges.ALL)
        for (exchange in Exchanges.ALL) ExchangeHistories.forget(context, exchange)
        assertEquals("Forgetting the exchanges keeps the prices", 64_000.0,
            ExchangeDayPrices.book(context).usd(btc, day)!!, 0.0)
    }

    @Test fun aDamagedFileReadsAsAnEmptyBookAndIsWrittenAnew() = runTest {
        file.parentFile!!.mkdirs()
        file.writeText("""{"version":1,"prices":{""")

        assertNull(ExchangeDayPrices.book(context).usd(btc, day))
        assertTrue(ExchangeDayPrices.find(context, setOf(btc to day), Source(mapOf((btc to day) to 64_000.0))))

        assertEquals(64_000.0, DayPriceBook.decode(file.readText()).usd(btc, day)!!, 0.0)
    }

    @Test fun nothingNeededAsksNothing() = runTest {
        val source = Source(emptyMap())

        assertFalse(ExchangeDayPrices.find(context, emptySet(), source))
        assertFalse(ExchangeDayPrices.find(context, setOf(Leg.Usd to day), source))

        assertEquals(emptyList<Set<Pair<Leg, String>>>(), source.asked)
        assertFalse(file.exists())
    }
}
