package com.coinfolio.portfolio.data

import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Frankfurter's daily rates: the address asked, and what is read from its answer. No network here; one answer is a
 * real one, saved from the service for 1–9 December 2024 with the euro and the rouble.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FrankfurterRatesTest {
    private fun day(text: String) = LocalDate.parse(text)

    private fun saved(): String = javaClass.classLoader!!
        .getResourceAsStream("fx/frankfurter-usd-eur-rub-2024-12-01-to-09.json")!!
        .use { it.readBytes().toString(Charsets.UTF_8) }

    @Test fun asksForOneCurrencyAgainstTheDollarOverTheDays() {
        assertEquals(
            "https://api.frankfurter.dev/v2/rates?from=2024-12-01&to=2024-12-09&base=USD&quotes=RUB",
            FrankfurterRates.url("RUB", day("2024-12-01"), day("2024-12-09")),
        )
    }

    @Test fun onlyTheCurrenciesOfDealsAreAskedFor() {
        for (code in listOf("USD", "BTC", "rub", "", "RUB,EUR", "RUB&base=EUR")) {
            assertThrows(code, IllegalArgumentException::class.java) {
                FrankfurterRates.url(code, day("2024-12-01"), day("2024-12-09"))
            }
        }
    }

    @Test fun theSavedAnswerGivesEachDayOfTheAskedCurrencyOnly() {
        val rub = FrankfurterRates.parse(saved(), "RUB")
        assertEquals((1..9).map { day("2024-12-0$it") }, rub.keys.toList())
        assertEquals(107.91, rub.getValue(day("2024-12-01")), 0.0)
        assertEquals(101.3, rub.getValue(day("2024-12-07")), 0.0)
        assertEquals(100.15, rub.getValue(day("2024-12-09")), 0.0)
        val eur = FrankfurterRates.parse(saved(), "EUR")
        assertEquals(9, eur.size)
        assertEquals(0.9463, eur.getValue(day("2024-12-01")), 0.0)
        assertEquals(0.94557, eur.getValue(day("2024-12-09")), 0.0)
        assertTrue(FrankfurterRates.parse(saved(), "ILS").isEmpty())
    }

    @Test fun rowsThatAreNotARateOfTheCurrencyForOneDollarAreLeftOut() {
        val raw = """[
            {"date":"2024-12-02","base":"USD","quote":"EUR","rate":0.95},
            {"date":"2024-12-03","base":"EUR","quote":"USD","rate":1.05},
            {"date":"2024-12-03","base":"GBP","quote":"EUR","rate":1.2},
            {"date":"2024-12-04","base":"USD","quote":"GBP","rate":0.79},
            {"date":"04.12.2024","base":"USD","quote":"EUR","rate":0.96},
            {"date":"2024-12-05","base":"USD","quote":"EUR","rate":0},
            {"date":"2024-12-06","base":"USD","quote":"EUR","rate":-0.9},
            {"date":"2024-12-07","base":"USD","quote":"EUR","rate":"many"},
            {"date":"2024-12-08","base":"USD","quote":"EUR"},
            {"date":"2024-12-09","base":"USD","quote":"EUR","rate":"1e400"},
            {"base":"USD","quote":"EUR","rate":0.97},
            "2024-12-09", 0.98, null,
            {"date":"2024-12-10","base":"USD","quote":"EUR","rate":"0.99"}
        ]"""
        assertEquals(
            mapOf(day("2024-12-02") to 0.95, day("2024-12-10") to 0.99),
            FrankfurterRates.parse(raw, "EUR"),
        )
    }

    @Test fun aNumberBeyondADoubleMakesTheAnswerUnreadable() {
        val raw = """[{"date":"2024-12-02","base":"USD","quote":"EUR","rate":0.95},
            {"date":"2024-12-09","base":"USD","quote":"EUR","rate":1e400}]"""
        assertThrows(IOException::class.java) { FrankfurterRates.parse(raw, "EUR") }
    }

    @Test fun anEmptyListIsNoRates() {
        assertTrue(FrankfurterRates.parse("[]", "EUR").isEmpty())
    }

    @Test fun anAnswerThatIsNotAListIsAnError() {
        for (raw in listOf("""{"message":"not found"}""", "", "<html></html>", "[{\"date\"")) {
            val error = assertThrows(raw, IOException::class.java) { FrankfurterRates.parse(raw, "EUR") }
            assertTrue(error.message, error.message!!.contains("Frankfurter"))
        }
    }
}
