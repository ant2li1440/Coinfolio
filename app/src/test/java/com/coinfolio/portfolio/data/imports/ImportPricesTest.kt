package com.coinfolio.portfolio.data.imports

import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.HistoricalPriceClient.Cancellation
import java.io.IOException
import java.io.InterruptedIOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The USD prices a trades file needs, asked of sources the test makes up; nothing goes to the network. */
class ImportPricesTest {
    private val bitcoin = Leg.Coin("bitcoin", "BTC")
    private val ether = Leg.Coin("ethereum", "ETH")
    private val euro = Leg.Money("EUR")
    private val today: LocalDate = LocalDate.parse("2024-03-12")
    private val asked = mutableListOf<String>()

    /** A coin source called [name] that has [closes] (coin id → day → close), or that fails with [failure]. */
    private fun source(name: String, closes: Map<String, Map<String, Double>>, failure: String? = null) =
        CoinCloses { id, from, through ->
            asked += "$name $id $from..$through"
            if (failure != null) throw IOException(failure)
            closes[id].orEmpty()
        }

    private val noCurrencies = FxHistory.Source { code, _, _ -> throw AssertionError("asked for $code") }

    private fun prices(vararg coins: CoinCloses, currencies: FxHistory.Source = noCurrencies) =
        ImportPrices(currencies, { coins.toList() }, { today }, Dispatchers.Unconfined)

    private fun FoundPrices.of(leg: Leg, vararg days: String) = days.map { usd(leg, it) }

    @Test fun aCurrencyIsOneOverItsRateAndADayWithoutOneTakesTheLastWithinAWeek() {
        val currencies = FxHistory.Source { code, from, to ->
            asked += "$code $from..$to"
            mapOf(
                LocalDate.parse("2024-03-08") to 0.5,
                LocalDate.parse("2024-02-01") to 0.25,
                LocalDate.parse("2024-03-11") to 0.0,
            )
        }
        val needed = setOf(euro to "2024-03-10", euro to "2024-02-20", euro to "2024-03-08", euro to "2024-03-11")
        val found = prices(currencies = currencies).find(needed, Cancellation())
        assertEquals(
            listOf(2.0, null, 2.0, null),
            found.of(euro, "2024-03-10", "2024-02-20", "2024-03-08", "2024-03-11"),
        )
        assertEquals(listOf("EUR 2024-02-13..2024-03-12"), asked)
        assertEquals(emptyMap<Leg, String>(), found.problems)
    }

    @Test fun aCurrencyThatCannotBeHadSaysWhy() {
        val currencies = FxHistory.Source { _, _, _ -> throw IOException("Frankfurter не отвечает") }
        val found = prices(currencies = currencies).find(setOf(euro to "2024-03-10"), Cancellation())
        assertEquals(listOf(null), found.of(euro, "2024-03-10"))
        assertEquals(mapOf(euro to "Frankfurter не отвечает"), found.problems)
    }

    @Test fun coinsAreAskedOfTheSourcesInTurnForTheDaysStillMissing() {
        val first = source("A", mapOf("bitcoin" to mapOf("2024-03-01" to 60000.0)))
        val second = source(
            "B",
            mapOf(
                "bitcoin" to mapOf("2024-03-01" to 1.0, "2024-03-05" to 61000.0),
                "ethereum" to mapOf("2024-03-05" to 3000.0),
            ),
        )
        val needed = setOf(bitcoin to "2024-03-01", bitcoin to "2024-03-05", ether to "2024-03-05")
        val found = prices(first, second).find(needed, Cancellation())
        assertEquals(listOf(60000.0, 61000.0), found.of(bitcoin, "2024-03-01", "2024-03-05"))
        assertEquals(listOf(3000.0), found.of(ether, "2024-03-05"))
        assertEquals(
            listOf(
                "A bitcoin 2024-03-01..2024-03-05",
                "B bitcoin 2024-03-05..2024-03-05",
                "A ethereum 2024-03-05..2024-03-05",
                "B ethereum 2024-03-05..2024-03-05",
            ),
            asked,
        )
        assertEquals(emptyMap<Leg, String>(), found.problems)
    }

    @Test fun aFailingSourceIsPassedOverAndItsReasonKeptWhileDaysAreMissing() {
        val failing = source("A", emptyMap(), failure = "лимит запросов")
        val second = source("B", mapOf("bitcoin" to mapOf("2023-01-01" to 16000.0, "2024-03-01" to 60000.0)))
        val needed = setOf(bitcoin to "2023-01-01", bitcoin to "2024-03-01", ether to "2024-03-01")
        val found = prices(failing, second).find(needed, Cancellation())
        assertEquals(listOf(16000.0, 60000.0), found.of(bitcoin, "2023-01-01", "2024-03-01"))
        assertEquals(listOf(null), found.of(ether, "2024-03-01"))
        assertEquals(mapOf(ether to "лимит запросов"), found.problems)
        assertEquals(
            listOf(
                "A bitcoin 2023-01-01..2023-01-01",
                "B bitcoin 2023-01-01..2023-01-01",
                "B bitcoin 2024-03-01..2024-03-01",
                "A ethereum 2024-03-01..2024-03-01",
                "B ethereum 2024-03-01..2024-03-01",
            ),
            asked,
        )
    }

    @Test fun closesThatAreNotPricesAreAskedOfTheNextSource() {
        val unusable = mapOf("2024-03-01" to 0.0, "2024-03-02" to Double.POSITIVE_INFINITY)
        val first = source("A", mapOf("bitcoin" to unusable))
        val second = source("B", mapOf("bitcoin" to mapOf("2024-03-01" to 5.0, "2024-03-02" to 6.0)))
        val found = prices(first, second).find(setOf(bitcoin to "2024-03-01", bitcoin to "2024-03-02"), Cancellation())
        assertEquals(listOf(5.0, 6.0), found.of(bitcoin, "2024-03-01", "2024-03-02"))
    }

    @Test fun onlyFinishedDaysAreAskedFor() {
        val first = source("A", mapOf("bitcoin" to mapOf("2024-03-11" to 1.0, "2024-03-12" to 2.0)))
        val needed = setOf(bitcoin to "2024-03-11", bitcoin to "2024-03-12", bitcoin to "2024-03-13")
        val found = prices(first).find(needed, Cancellation())
        assertEquals(listOf(1.0, null, null), found.of(bitcoin, "2024-03-11", "2024-03-12", "2024-03-13"))
        assertEquals(listOf("A bitcoin 2024-03-11..2024-03-11"), asked)
    }

    @Test fun pagesSpanAtMostPageDaysAndLeaveOutTheDaysBetween() {
        val start = LocalDate.parse("2020-01-01")
        val days = sortedSetOf(start, start.plusDays(5), start.plusDays(298), start.plusDays(299), start.plusDays(1000))
        assertEquals(
            listOf(
                start to start.plusDays(298),
                start.plusDays(299) to start.plusDays(299),
                start.plusDays(1000) to start.plusDays(1000),
            ),
            ImportPrices.pages(days),
        )
    }

    /** A coin source that cancels [cancel] when it is asked, and has nothing. */
    private fun cancelling(cancel: Cancellation) = CoinCloses { id, from, _ ->
        asked += "A $id $from"
        cancel.cancel()
        emptyMap()
    }

    private val emptyCurrencies = FxHistory.Source { code, _, _ ->
        asked += code
        emptyMap()
    }

    @Test fun cancellingStopsTheAskingBetweenPagesAndSources() {
        val cancel = Cancellation()
        val needed = setOf(bitcoin to "2023-01-01", bitcoin to "2024-03-01")
        assertThrows(InterruptedIOException::class.java) {
            prices(cancelling(cancel), source("B", emptyMap())).find(needed, cancel)
        }
        assertEquals(listOf("A bitcoin 2023-01-01"), asked)
    }

    @Test fun cancellingStopsTheAskingBetweenCoinsAndCurrencies() {
        val cancel = Cancellation()
        val needed = setOf(bitcoin to "2024-03-01", euro to "2024-03-01")
        assertThrows(InterruptedIOException::class.java) {
            prices(cancelling(cancel), currencies = emptyCurrencies).find(needed, cancel)
        }
        assertEquals(listOf("A bitcoin 2024-03-01"), asked)
    }

    @Test fun anInterruptedRequestIsNotPassedOver() {
        val interrupted = CoinCloses { _, _, _ -> throw InterruptedIOException() }
        assertThrows(InterruptedIOException::class.java) {
            prices(interrupted, source("B", emptyMap())).find(setOf(bitcoin to "2024-03-01"), Cancellation())
        }
        assertEquals(emptyList<String>(), asked)
        val currencies = FxHistory.Source { _, _, _ -> throw InterruptedIOException() }
        assertThrows(InterruptedIOException::class.java) {
            prices(currencies = currencies).find(setOf(euro to "2024-03-01"), Cancellation())
        }
    }

    @Test fun dollarsNeedNoPriceAndTheSuspendingFindGivesTheSame() {
        val first = source("A", mapOf("bitcoin" to mapOf("2024-03-01" to 60000.0)))
        val found = runBlocking { prices(first).find(setOf(bitcoin to "2024-03-01", Leg.Usd to "2024-03-01")) }
        assertEquals(listOf(60000.0), found.of(bitcoin, "2024-03-01"))
        assertEquals(listOf("A bitcoin 2024-03-01..2024-03-01"), asked)
    }
}
