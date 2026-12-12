package com.coinfolio.portfolio.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The daily rates of one currency: which rate a day takes, and which days are asked for to fill the gaps. */
class FxDaysTest {
    private fun day(text: String) = LocalDate.parse(text)

    /** Friday 6 and Monday 9 December 2024, with the weekend between them unpublished. */
    private val december = FxDays("EUR", mapOf(day("2024-12-06") to 0.946, day("2024-12-09") to 0.9456), 1_000)

    @Test fun aPublishedDayTakesItsOwnRate() {
        assertEquals(0.946, december.on(day("2024-12-06"))!!, 0.0)
        assertEquals(0.9456, december.on(day("2024-12-09"))!!, 0.0)
    }

    @Test fun anUnpublishedDayTakesTheLastRateWithinAWeek() {
        assertEquals(0.946, december.on(day("2024-12-07"))!!, 0.0)
        assertEquals(0.946, december.on(day("2024-12-08"))!!, 0.0)
        assertEquals(0.9456, december.on(day("2024-12-16"))!!, 0.0)
        assertNull(december.on(day("2024-12-17")))
    }

    @Test fun aDayBeforeTheFirstRateHasNone() {
        assertNull(december.on(day("2024-12-05")))
        assertNull(FxDays.none("EUR").on(day("2024-12-06")))
    }

    @Test fun freshRatesAreLaidOverTheKeptOnes() {
        val fresh = december.with(mapOf(day("2024-12-09") to 0.95, day("2024-12-10") to 0.951), 2_000)
        assertEquals(
            mapOf(day("2024-12-06") to 0.946, day("2024-12-09") to 0.95, day("2024-12-10") to 0.951),
            fresh.rates,
        )
        assertEquals(2_000L, fresh.checkedAt)
        assertEquals("EUR", fresh.currency)
        assertEquals(0.9456, december.on(day("2024-12-09"))!!, 0.0)
        assertEquals(1_000L, december.checkedAt)
    }

    @Test fun withoutRatesEveryDayFromTheFirstIsAskedFor() {
        assertEquals(
            day("2021-03-04") to day("2024-12-20"),
            FxDays.none("EUR").toAsk(day("2021-03-04"), day("2024-12-20")),
        )
    }

    /** Rates kept from 1 November to 9 December 2024. */
    private val autumn = FxDays("EUR", mapOf(day("2024-11-01") to 0.92, day("2024-12-09") to 0.9456), 1_000)

    @Test fun theLastKnownWeekAndTheNewDaysAreAskedFor() {
        assertEquals(day("2024-12-02") to day("2024-12-20"), autumn.toAsk(day("2024-11-01"), day("2024-12-20")))
        assertEquals(day("2024-12-02") to day("2024-12-09"), autumn.toAsk(day("2024-11-15"), day("2024-12-09")))
    }

    @Test fun aFirstDayInsideTheKnownWeekIsWhereTheQuestionStarts() {
        assertEquals(day("2024-12-08") to day("2024-12-20"), autumn.toAsk(day("2024-12-08"), day("2024-12-20")))
        assertEquals(day("2025-02-01") to day("2025-03-01"), autumn.toAsk(day("2025-02-01"), day("2025-03-01")))
    }

    @Test fun aFirstDayBeforeTheKnownOnesAsksForAllDaysAgain() {
        assertEquals(day("2024-10-31") to day("2024-12-20"), autumn.toAsk(day("2024-10-31"), day("2024-12-20")))
    }

    @Test fun aFirstDayAfterTodayCountsAsToday() {
        assertEquals(
            day("2024-12-20") to day("2024-12-20"),
            FxDays.none("EUR").toAsk(day("2024-12-21"), day("2024-12-20")),
        )
        assertEquals(day("2024-12-20") to day("2024-12-20"), december.toAsk(day("2024-12-21"), day("2024-12-20")))
    }

    @Test fun keptRatesCannotBeChangedFromOutside() {
        val source = HashMap(mapOf(day("2024-12-06") to 0.946))
        val days = FxDays("EUR", source, 0)
        source[day("2024-12-06")] = 2.0
        assertEquals(0.946, days.on(day("2024-12-06"))!!, 0.0)
        try {
            @Suppress("UNCHECKED_CAST")
            (days.rates as MutableMap<LocalDate, Double>)[day("2024-12-07")] = 1.0
            throw AssertionError("the rates could be changed")
        } catch (expected: UnsupportedOperationException) {
            assertEquals(1, days.rates.size)
        }
    }
}
