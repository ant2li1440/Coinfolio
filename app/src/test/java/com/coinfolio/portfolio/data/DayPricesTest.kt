package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.CoinCloses
import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * A coin's price of a day for the swap form ([DayPrices.on]): the day's close, asked of the sources in turn, one
 * that fails or has no close of that day passed over; today, or a later day, gets yesterday's close, the latest there
 * is; with no source that has one, there is none.
 */
class DayPricesTest {
    private val asked = mutableListOf<String>()

    /** A source named [name] with the closes [has] by day, which notes what it is asked for. */
    private fun source(name: String, has: Map<String, Double>) = CoinCloses { id, from, through ->
        asked += "$name $id $from $through"
        has
    }

    private val failing = CoinCloses { id, _, _ ->
        asked += "failing $id"
        throw IOException("down")
    }

    private fun on(day: String, vararg sources: CoinCloses): List<Any> =
        DayPrices.on("chainlink", LocalDate.parse(day), TODAY, sources.toList())
            .let { listOf(it.usd, it.day.toString()) }

    @Test fun theFirstSourceWithTheDaysCloseGivesIt() {
        val first = source("first", mapOf("2026-12-21" to 18.7))
        val second = source("second", mapOf("2026-12-21" to 19.0))
        assertEquals(listOf(18.7, "2026-12-21"), on("2026-12-21", first, second))
        assertEquals("One day, of no further source", listOf("first chainlink 2026-12-21 2026-12-21"), asked)
    }

    @Test fun aSourceThatFailsOrHasNoCloseOfTheDayIsPassedOver() {
        val other = source("other", mapOf("2026-12-20" to 17.0, "2026-12-22" to 0.0))
        val unusable = source("unusable", mapOf("2026-12-21" to 0.0))
        val infinite = source("infinite", mapOf("2026-12-21" to Double.POSITIVE_INFINITY))
        val last = source("last", mapOf("2026-12-21" to 18.7))
        assertEquals(listOf(18.7, "2026-12-21"), on("2026-12-21", failing, other, unusable, infinite, last))
        assertEquals(5, asked.size)
    }

    @Test fun todayAndALaterDayGetYesterdaysClose() {
        val has = mapOf("2026-12-25" to 20.0, "2026-12-26" to 21.0, "2026-12-27" to 22.0)
        assertEquals("Today", listOf(20.0, "2026-12-25"), on("2026-12-26", source("a", has)))
        assertEquals("Tomorrow", listOf(20.0, "2026-12-25"), on("2026-12-27", source("a", has)))
        assertEquals("Yesterday is its own", listOf(20.0, "2026-12-25"), on("2026-12-25", source("a", has)))
        assertEquals("a chainlink 2026-12-25 2026-12-25", asked.distinct().single())
    }

    @Test fun withNoSourceThatHasOneThereIsNone() {
        assertThrows(IOException::class.java) { on("2026-12-21", failing, source("empty", emptyMap())) }
        assertThrows(IOException::class.java) { on("2026-12-21") }
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.parse("2026-12-26")
    }
}
