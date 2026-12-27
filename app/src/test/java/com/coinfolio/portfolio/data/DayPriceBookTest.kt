package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The book of past days' prices found for exchanges' records: what a price is kept under, which prices are worth
 * asking for, what an asking leaves in the book, and the text of version 1 it is kept as, pinned.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DayPriceBookTest {
    private val btc = Leg.Coin("bitcoin", "BTC")
    private val sol = Leg.Coin("solana", "SOL")
    private val eur = Leg.Money("EUR")
    private val hour = 3_600_000L
    private val now = 1_700_000_000_000

    private fun found(vararg prices: Pair<Pair<Leg, String>, Double>) =
        DayPrices { leg, day -> prices.toMap()[leg to day] }

    @Test fun aPriceIsKeptByItsCoinOrCurrencyAndItsDay() {
        val book = DayPriceBook().with(
            setOf(btc to "2024-03-05", eur to "2024-03-05"),
            found((btc to "2024-03-05") to 64_000.0, (eur to "2024-03-05") to 1.1),
            now,
        )

        assertEquals(64_000.0, book.usd(btc, "2024-03-05")!!, 0.0)
        assertEquals("The symbol an exchange calls the coin by does not matter", 64_000.0,
            book.usd(Leg.Coin("bitcoin", "XBT"), "2024-03-05")!!, 0.0)
        assertEquals(1.1, book.usd(eur, "2024-03-05")!!, 0.0)
        assertNull("Another day", book.usd(btc, "2024-03-06"))
        // A coin whose id is a currency's code is not that currency.
        assertNull(book.usd(Leg.Coin("EUR", "EUR"), "2024-03-05"))
        assertNull("Dollars need no price", book.usd(Leg.Usd, "2024-03-05"))
    }

    @Test fun whatWasNotFoundIsNotAskedForAgainForSixHours() {
        val needed = setOf(btc to "2024-03-05", sol to "2024-03-05", Leg.Usd to "2024-03-05")
        val book = DayPriceBook().with(setOf(btc to "2024-03-05", sol to "2024-03-05"),
            found((btc to "2024-03-05") to 64_000.0), now)

        // Nothing asked yet: all but dollars.
        val both = setOf<Pair<Leg, String>>(btc to "2024-03-05", sol to "2024-03-05")
        assertEquals(both, DayPriceBook().wanted(needed, now))
        assertEquals(emptySet<Pair<Leg, String>>(), book.wanted(needed, now + 6 * hour - 1))
        assertEquals(setOf<Pair<Leg, String>>(sol to "2024-03-05"), book.wanted(needed, now + 6 * hour))
        assertEquals("The phone's clock was set back", setOf<Pair<Leg, String>>(sol to "2024-03-05"),
            book.wanted(needed, now - 1))
        assertEquals("Another day of the same coin was never asked for", setOf<Pair<Leg, String>>(sol to "2024-03-06"),
            book.wanted(setOf(sol to "2024-03-06"), now))
    }

    @Test fun aPriceFoundLaterIsKeptAndNoLongerWaitedFor() {
        val asked = setOf<Pair<Leg, String>>(sol to "2024-03-05")
        val waiting = DayPriceBook().with(asked, found(), now)
        assertEquals(mapOf("c:solana@2024-03-05" to now), waiting.asked)

        val later = waiting.with(asked, found((sol to "2024-03-05") to 150.0), now + 6 * hour)

        assertEquals(mapOf("c:solana@2024-03-05" to 150.0), later.prices)
        assertEquals(emptyMap<String, Long>(), later.asked)
    }

    @Test fun eachPriceNotFoundWaitsFromWhenItWasAskedFor() {
        val first = DayPriceBook().with(setOf(sol to "2024-03-05"), found(), now)

        val second = first.with(setOf(eur to "2024-03-05"), found(), now + hour)

        assertEquals(mapOf("c:solana@2024-03-05" to now, "m:EUR@2024-03-05" to now + hour), second.asked)
        val needed = setOf(sol to "2024-03-05", eur to "2024-03-05")
        assertEquals(setOf<Pair<Leg, String>>(sol to "2024-03-05"), second.wanted(needed, now + 6 * hour))
    }

    @Test fun aPriceThatIsNoPriceIsNotKept() {
        val asked = setOf<Pair<Leg, String>>(btc to "2024-03-05", sol to "2024-03-05", eur to "2024-03-05")
        val book = DayPriceBook().with(
            asked,
            found((btc to "2024-03-05") to 0.0, (sol to "2024-03-05") to Double.NaN, (eur to "2024-03-05") to -1.0),
            now,
        )

        assertEquals(emptyMap<String, Double>(), book.prices)
        assertEquals(3, book.asked.size)
    }

    @Test fun whatWasFoundBeforeStaysWhenItIsNotFoundAgain() {
        val asked = setOf<Pair<Leg, String>>(btc to "2024-03-05")
        val book = DayPriceBook().with(asked, found((btc to "2024-03-05") to 64_000.0), now)

        val again = book.with(asked, found(), now + hour)

        assertEquals(64_000.0, again.usd(btc, "2024-03-05")!!, 0.0)
        assertEquals(emptyMap<String, Long>(), again.asked)
    }

    private val kept = DayPriceBook(
        mapOf("c:bitcoin@2024-03-05" to 64_000.5, "m:EUR@2024-03-05" to 1.0875, "c:solana@2024-03-06" to 0.1 + 0.2),
        mapOf("c:pepe@2024-03-05" to 1_700_000_000_000),
    )

    @Test fun theTextOfVersionOne() {
        assertEquals(
            """{"version":1,"prices":{"c:bitcoin@2024-03-05":64000.5,"c:solana@2024-03-06":0.30000000000000004,""" +
                """"m:EUR@2024-03-05":1.0875},"asked":{"c:pepe@2024-03-05":1700000000000}}""",
            kept.encode(),
        )
    }

    @Test fun whatIsWrittenIsWhatIsRead() {
        val read = DayPriceBook.decode(kept.encode())

        assertEquals(kept.prices, read.prices)
        assertEquals(kept.asked, read.asked)
    }

    @Test fun aTextThatIsNoBookReadsAsAnEmptyOne() {
        val texts = listOf(
            "",
            "{",
            """{"version":2,"prices":{"c:bitcoin@2024-03-05":1.5},"asked":{}}""",
            """{"version":0,"prices":{"c:bitcoin@2024-03-05":1.5},"asked":{}}""",
            """{"version":1,"asked":{}}""",
            """{"version":1,"prices":{"c:bitcoin@2024-03-05":"dear"},"asked":{}}""",
        )

        for (text in texts) {
            val read = DayPriceBook.decode(text)
            assertEquals(text, emptyMap<String, Double>(), read.prices)
            assertEquals(text, emptyMap<String, Long>(), read.asked)
        }
    }

    @Test fun aKeptPriceOfNothingIsDropped() {
        val text = """{"version":1,"prices":{"c:a@2024-03-05":0,"c:b@2024-03-05":2.5},"asked":{}}"""
        val read = DayPriceBook.decode(text)

        assertEquals(mapOf("c:b@2024-03-05" to 2.5), read.prices)
    }
}
