package com.coinfolio.portfolio

import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The rates of past days for the pages: asked for in the background only for a currency that has them and only when
 * those had are old or do not reach back far enough; taken only for the currency still in use, and the pages counted
 * again only when the rates are new.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DisplayRatesTest {
    @get:Rule val folder = TemporaryFolder()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val today = LocalDate.of(2026, 12, 12)
    private val first = LocalDate.of(2026, 11, 1)
    private val start = 1_000_000_000L
    private val sixHours = 6 * 60 * 60 * 1000L

    @Volatile private var now = start

    @Volatile private var failing = false

    @Volatile private var gate: CountDownLatch? = null

    /** How many times the background task ran, and how many times it reached the network. */
    private val asked = AtomicInteger()
    private val fetched = AtomicInteger()
    private var changes = 0
    private val work = SerialWork(Dispatchers.IO)
    private lateinit var rates: DisplayRates
    private lateinit var currencyBefore: String
    private lateinit var ratesBefore: Map<String, Double>

    @Before fun begin() {
        currencyBefore = Formats.currency
        ratesBefore = Formats.rates
        Formats.rates = mapOf("EUR" to 0.9, "ILS" to 3.6, "GBP" to 0.75)
        Formats.currency = "EUR"
        // 3.5 shekels for a dollar on every past day; 0.8 of any other currency.
        val source = FxHistory.Source { currency, from, to ->
            gate?.await(5, TimeUnit.SECONDS)
            fetched.incrementAndGet()
            if (failing) throw IOException("offline")
            generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }
                .associateWith { if (currency == "ILS") 3.5 else 0.8 }
        }
        val history = FxHistory(folder.root, source, clock = { now })
        rates = DisplayRates({ asked.incrementAndGet(); history }, work, { changes++ }, { now })
    }

    @After fun end() {
        Formats.currency = currencyBefore
        Formats.rates = ratesBefore
    }

    /** Lets every task handed to the lane so far answer: a task answers only after those before it. */
    private fun settle() {
        var done = false
        work.submit(activity, { Unit }) { done = true }
        val end = System.currentTimeMillis() + 5000
        while (!done && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("the lane answered", done)
    }

    private fun purchase(id: String, date: String) = Portfolio.Purchase(id, "bitcoin", 1.0, 100.0, date)

    private fun pastRate(): Double? = rates.display(today).days.on(first)

    @Test fun theFirstDayIsTheEarliestDateThatReads() {
        val buys = listOf(purchase("p1", "2025-03-01"), purchase("p2", "not a date"), purchase("p3", "2025-02-10"))
        val fee = Portfolio.BalanceOperation("f1", "bitcoin", "fee", -0.1, "2025-01-31", "")
        assertEquals(LocalDate.of(2025, 1, 31), DisplayRates.firstDay(buys, listOf(fee)))
        assertEquals(LocalDate.of(2025, 2, 10), DisplayRates.firstDay(buys, emptyList()))
        assertEquals(LocalDate.of(2025, 1, 31), DisplayRates.firstDay(emptyList(), listOf(fee)))
        assertNull(DisplayRates.firstDay(emptyList(), emptyList()))
        assertNull(DisplayRates.firstDay(listOf(purchase("p2", "not a date")), emptyList()))
    }

    @Test fun theRatesOfTheDisplayCurrencyComeAndArePutToUse() {
        assertNull("none known before", pastRate())
        assertEquals(0, rates.revision)
        rates.refresh(activity, first, today)
        settle()
        assertEquals(1, fetched.get())
        assertEquals("the pages are counted again", 1, changes)
        assertEquals("…and what was counted with none is not kept", 1, rates.revision)
        val display = rates.display(today)
        assertEquals("EUR", display.code)
        assertEquals(0.9, display.now!!, 0.0)
        assertEquals(today, display.today)
        assertEquals(0.8, display.days.on(first)!!, 0.0)
        assertEquals(0.8, display.days.on(today.minusDays(1))!!, 0.0)
    }

    @Test fun inDollarsACoinOrWithoutRecordsNothingIsAsked() {
        rates.refresh(activity, null, today)
        Formats.currency = "USD"
        rates.refresh(activity, first, today)
        Formats.currency = "BTC"
        rates.refresh(activity, first, today)
        Formats.currency = "ETH"
        rates.refresh(activity, first, today)
        settle()
        assertEquals(0, asked.get())
        assertEquals(0, changes)
    }

    @Test fun recentRatesThatReachBackFarEnoughAreNotAskedAgain() {
        rates.refresh(activity, first, today)
        settle()
        rates.refresh(activity, first.plusDays(3), today)
        settle()
        assertEquals("recent and far enough back", 1, asked.get())
        now = start + sixHours - 1
        rates.refresh(activity, first, today)
        settle()
        assertEquals("still recent", 1, asked.get())
        rates.refresh(activity, first.minusDays(1), today)
        settle()
        assertEquals("an earlier record needs earlier days", 2, asked.get())
        assertEquals("a day more: counted again", 2, changes)
        now += sixHours
        rates.refresh(activity, first, today)
        settle()
        assertEquals("six hours on, asked again", 3, asked.get())
        now = start - 1
        rates.refresh(activity, first, today)
        settle()
        assertEquals("a clock set back asks again", 4, asked.get())
    }

    @Test fun theSameRatesAgainAreKeptWithoutCountingAgain() {
        rates.refresh(activity, first, today)
        settle()
        now = start + sixHours
        rates.refresh(activity, first, today)
        settle()
        assertEquals("asked again after six hours", 2, fetched.get())
        assertEquals("the same rates: nothing to count again", 1, changes)
        assertEquals(1, rates.revision)
        now = start + 2 * sixHours - 1
        rates.refresh(activity, first, today)
        settle()
        assertEquals("…and recent from when they were asked for", 2, asked.get())
    }

    @Test fun ratesForACurrencyNoLongerInUseAreNotTaken() {
        val gate = CountDownLatch(1)
        this.gate = gate
        rates.refresh(activity, first, today)
        Formats.currency = "ILS"
        gate.countDown()
        settle()
        assertEquals("the euro rates came", 1, fetched.get())
        assertEquals("…but the pages show shekels", 0, changes)
        assertEquals(0, rates.revision)
        assertNull(pastRate())
        Formats.currency = "EUR"
        assertNull("not taken for later either", pastRate())
    }

    @Test fun eachCurrencyHasItsOwnRates() {
        rates.refresh(activity, first, today)
        settle()
        Formats.currency = "ILS"
        assertNull("euro rates are not shekel rates", pastRate())
        rates.refresh(activity, first, today)
        settle()
        assertEquals(2, changes)
        assertEquals(3.5, pastRate()!!, 0.0)
        Formats.currency = "EUR"
        rates.refresh(activity, first, today)
        settle()
        assertEquals("the euro rates kept on the phone", 2, fetched.get())
        assertEquals(3, changes)
        assertEquals(0.8, pastRate()!!, 0.0)
    }

    @Test fun anotherCurrencyIsCountedAgainEvenWithTheSameRates() {
        rates.refresh(activity, first, today)
        settle()
        Formats.currency = "GBP"
        rates.refresh(activity, first, today)
        settle()
        assertEquals("the same numbers, but of pounds", 2, changes)
        assertEquals(2, rates.revision)
        assertEquals(0.8, pastRate()!!, 0.0)
    }

    @Test fun withoutTheNetworkTheRatesHadStay() {
        failing = true
        rates.refresh(activity, first, today)
        settle()
        assertEquals(1, fetched.get())
        assertEquals("no rates: nothing to count again", 0, changes)
        assertNull(pastRate())
        failing = false
        now += FxHistory.RETRY_MS
        rates.refresh(activity, first, today)
        settle()
        assertEquals(1, changes)
        failing = true
        rates.refresh(activity, first.minusDays(10), today)
        settle()
        assertEquals("asked, but the network failed", 3, fetched.get())
        assertEquals("the same rates again", 1, changes)
        assertEquals(0.8, pastRate()!!, 0.0)
    }
}
