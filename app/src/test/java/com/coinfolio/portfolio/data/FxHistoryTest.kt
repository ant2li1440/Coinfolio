package com.coinfolio.portfolio.data

import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Bringing the daily rates up to date: what is asked of the source, when nothing is, and what is kept. The source is
 * a stand-in that says what it was asked; no network here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FxHistoryTest {
    @get:Rule val folder = TemporaryFolder()

    private fun day(text: String) = LocalDate.parse(text)

    private val asked = mutableListOf<String>()
    private var time = 1_000_000_000_000L
    private val sixHours = 6 * 60 * 60 * 1000L
    private val fiveMinutes = 5 * 60 * 1000L
    private var failing = false

    /** A euro at 0.9 on every day asked for. */
    private val source = FxHistory.Source { currency, from, to ->
        asked += "$currency $from $to"
        if (failing) throw IOException("offline")
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.associateWith { 0.9 }
    }

    private fun history() = FxHistory(folder.root, source) { time }

    @Test fun theFirstTimeEveryDayFromTheFirstRecordIsAskedForAndKept() {
        val days = history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        assertEquals(listOf("EUR 2024-12-01 2024-12-10"), asked)
        assertEquals(10, days.rates.size)
        assertEquals(time, days.checkedAt)
        assertEquals(days.rates, history().kept("EUR").rates)
    }

    @Test fun recentRatesThatReachBackFarEnoughAreNotAskedForAgain() {
        history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        time += sixHours - 1
        val days = history().upToDate("EUR", day("2024-12-03"), day("2024-12-10"))
        assertEquals(1, asked.size)
        assertEquals(10, days.rates.size)
    }

    @Test fun afterSixHoursTheLastWeekAndTheNewDaysAreAskedFor() {
        history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        time += sixHours
        val days = history().upToDate("EUR", day("2024-12-01"), day("2024-12-12"))
        assertEquals("EUR 2024-12-03 2024-12-12", asked.last())
        assertEquals(12, days.rates.size)
    }

    @Test fun aRecordBeforeTheKeptDaysAsksForAllDaysAtOnce() {
        history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        history().upToDate("EUR", day("2024-11-20"), day("2024-12-10"))
        assertEquals("EUR 2024-11-20 2024-12-10", asked.last())
        assertEquals(21, history().kept("EUR").rates.size)
    }

    @Test fun whenAskingFailsTheKeptRatesStay() {
        history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        time += sixHours
        failing = true
        val days = history().upToDate("EUR", day("2024-12-01"), day("2024-12-12"))
        assertEquals(10, days.rates.size)
        assertEquals(10, history().kept("EUR").rates.size)
    }

    @Test fun afterAFailureTheSourceRestsFiveMinutes() {
        failing = true
        history().let { h ->
            h.upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
            time += fiveMinutes - 1
            h.upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
            assertEquals(1, asked.size)
            failing = false
            time += 1
            assertEquals(10, h.upToDate("EUR", day("2024-12-01"), day("2024-12-10")).rates.size)
            assertEquals(2, asked.size)
        }
    }

    @Test fun aClockThatWentBackAfterAFailureAsksAgain() {
        val h = history()
        failing = true
        h.upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        failing = false
        time -= 1
        assertEquals(10, h.upToDate("EUR", day("2024-12-01"), day("2024-12-10")).rates.size)
        assertEquals(2, asked.size)
    }

    @Test fun aFailureOfOneCurrencyDoesNotRestAnother() {
        val h = history()
        failing = true
        h.upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        failing = false
        assertEquals(10, h.upToDate("RUB", day("2024-12-01"), day("2024-12-10")).rates.size)
        assertEquals(listOf("EUR 2024-12-01 2024-12-10", "RUB 2024-12-01 2024-12-10"), asked)
    }

    @Test fun ratesThatCannotBeKeptAreStillGivenAndAskedForAgain() {
        val notAFolder = folder.newFile("taken")
        val h = FxHistory(notAFolder, source) { time }
        assertEquals(10, h.upToDate("EUR", day("2024-12-01"), day("2024-12-10")).rates.size)
        assertTrue(h.kept("EUR").rates.isEmpty())
        h.upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        assertEquals(2, asked.size)
    }

    @Test fun aClockThatWentBackAsksAgain() {
        history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        time -= 1
        history().upToDate("EUR", day("2024-12-01"), day("2024-12-10"))
        assertEquals(2, asked.size)
    }

    @Test fun dollarsAndBitcoinHaveNoDailyRates() {
        for (code in listOf("USD", "BTC")) {
            assertTrue(history().upToDate(code, day("2024-12-01"), day("2024-12-10")).rates.isEmpty())
            assertTrue(history().kept(code).rates.isEmpty())
        }
        assertTrue(asked.isEmpty())
    }
}
