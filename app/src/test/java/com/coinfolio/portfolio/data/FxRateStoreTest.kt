package com.coinfolio.portfolio.data

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The daily rates kept on the phone: what is written is read back, each currency in its own file, and a file that
 * is missing, damaged or not of this store reads as no rates, to be fetched again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FxRateStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun day(text: String) = LocalDate.parse(text)

    private val euro =
        FxDays("EUR", mapOf(day("2024-12-06") to 0.94587, day("2024-12-09") to 0.94557), 1_733_788_800_000)

    private fun file(code: String) = File(folder.root, "fx-daily-usd-$code")

    private fun assertNone(days: FxDays, currency: String) {
        assertEquals(currency, days.currency)
        assertTrue(days.rates.isEmpty())
        assertEquals(0L, days.checkedAt)
    }

    @Test fun whatIsWrittenIsReadBack() {
        FxRateStore(folder.root, "EUR").write(euro)
        val read = FxRateStore(folder.root, "EUR").read()
        assertEquals(euro.rates, read.rates)
        assertEquals(euro.checkedAt, read.checkedAt)
        assertEquals("EUR", read.currency)
    }

    @Test fun aNewWriteTakesThePlaceOfTheOld() {
        val store = FxRateStore(folder.root, "EUR")
        store.write(euro)
        store.write(euro.with(mapOf(day("2024-12-10") to 0.95), 1_733_875_200_000))
        assertEquals(3, store.read().rates.size)
        assertEquals(1_733_875_200_000L, store.read().checkedAt)
    }

    @Test fun eachCurrencyHasItsOwnFile() {
        FxRateStore(folder.root, "EUR").write(euro)
        assertNone(FxRateStore(folder.root, "RUB").read(), "RUB")
        assertTrue(file("eur").isFile)
    }

    @Test fun noFileIsNoRates() {
        assertNone(FxRateStore(folder.root, "EUR").read(), "EUR")
    }

    @Test fun aFileThatIsNotOfThisStoreIsNoRates() {
        val good = """"base":"USD","quote":"EUR","checkedAt":5,"rates":{"2024-12-06":0.94587}"""
        for (text in listOf(
            "",
            "not json",
            """{"version":1,$good""",
            """{"version":2,$good}""",
            """{"version":1,"source":"frankfurter","base":"EUR","quote":"EUR","checkedAt":5,"rates":{}}""",
            """{"version":1,"source":"frankfurter","base":"USD","quote":"RUB","checkedAt":5,"rates":{}}""",
            """{"version":1,"base":"USD","quote":"EUR","checkedAt":5,"rates":{"06.12.2024":0.94587}}""",
            """{"version":1,"base":"USD","quote":"EUR","checkedAt":5,"rates":{"2024-12-06":0}}""",
            """{"version":1,"base":"USD","quote":"EUR","checkedAt":5,"rates":{"2024-12-06":-1}}""",
            """{"version":1,"base":"USD","quote":"EUR","checkedAt":5,"rates":{"2024-12-06":"many"}}""",
            """{"version":1,"base":"USD","quote":"EUR","rates":{"2024-12-06":0.94587}}""",
            """{"version":1,"base":"USD","quote":"EUR","checkedAt":5}""",
        )) {
            file("eur").writeText(text)
            val read = FxRateStore(folder.root, "EUR").read()
            assertTrue(text, read.rates.isEmpty() && read.checkedAt == 0L)
        }
        file("eur").writeText("""{"version":1,$good}""")
        assertEquals(mapOf(day("2024-12-06") to 0.94587), FxRateStore(folder.root, "EUR").read().rates)
    }

    @Test fun anOversizedFileIsNoRates() {
        FxRateStore(folder.root, "EUR").write(euro)
        val text = file("eur").readText()
        file("eur").writeText(text + " ".repeat(4 * 1024 * 1024 + 1 - text.length))
        assertNone(FxRateStore(folder.root, "EUR").read(), "EUR")
        file("eur").writeText(text + " ".repeat(4 * 1024 * 1024 - text.length))
        assertEquals(euro.rates, FxRateStore(folder.root, "EUR").read().rates)
    }

    @Test fun onlyTheCurrenciesOfDealsHaveAFile() {
        for (code in listOf("USD", "BTC", "eur", "", "../EUR")) {
            assertThrows(code, IllegalArgumentException::class.java) { FxRateStore(folder.root, code) }
        }
    }

    @Test fun ratesOfAnotherCurrencyAreNotWrittenInto() {
        assertThrows(IllegalArgumentException::class.java) { FxRateStore(folder.root, "RUB").write(euro) }
        assertTrue(!file("rub").exists())
    }
}
