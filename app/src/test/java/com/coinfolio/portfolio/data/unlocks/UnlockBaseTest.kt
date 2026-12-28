package com.coinfolio.portfolio.data.unlocks

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The base of unlocks that goes with the app, what is read of a base, and the calendar made of it. */
class UnlockBaseTest {
    private val text = File("../site/data/unlocks.json").readText()
    private val base = UnlockBaseText.read(text)!!
    private val today = LocalDate.of(2026, 12, 28)

    private fun coin(ticker: String) = base.coins.single { it.ticker == ticker }

    private fun coming(ticker: String, on: LocalDate = today) = UnlockCalendar.coming(listOf(coin(ticker)), on)

    private fun days(ticker: String) = coming(ticker).map { it.on.day.toString() to it.amount }

    @Test fun theAppsBaseSaysWhatTheProjectsPublished() {
        assertEquals(listOf("2027-01-16", "2027-02-16", "2027-03-16").map { it to 92_645_833.0 }, days("ARB"))
        assertEquals(listOf("2027-01-15", "2027-02-15", "2027-03-15").map { it to 127_000_000.0 }, days("STRK"))
        assertEquals(listOf("2027-05-19" to 2_125_000_000.0), days("PYTH"))
        assertEquals("2027-01-05" to 93_750_000.0, days("ENA").first())
        assertEquals("2028-03-05", days("ENA").last().first)
        assertEquals("2028-09-25" to 227_777_778.0, days("XPL").last())
        assertEquals(6, days("DBR").size)
        assertEquals("2027-01-17" to 618_333_332.0, days("DBR").first())
        assertEquals(6, coming("DBR").first().parts.size)
        assertEquals(12, days("XRP").size)
        assertEquals(listOf(UnlockNote.RELOCKED), coin("XRP").notes)
        assertEquals("2029-08-05", days("PROVE").last().first)
    }

    @Test fun everyCoinHasASourceADayOfTheCheckAndSomebodyWhoGetsTheTokens() {
        assertEquals(13, base.coins.size)
        assertEquals(base.coins.size, base.coins.distinctBy { it.id }.size)
        for (coin in base.coins) {
            assertTrue(coin.ticker, coin.checked <= base.checked && coin.source.startsWith("https://"))
            assertTrue(coin.ticker, coin.groups.none { UnlockParty.OTHERS in it.parties })
        }
    }

    @Test fun aMonthNamedWholeStaysUntilItsEnd() {
        val first = coming("EIGEN", LocalDate.of(2026, 12, 31)).first()
        assertEquals(UnlockDay(LocalDate.of(2026, 12, 1), wholeMonth = true), first.on)
        assertEquals("2027-01-01", coming("EIGEN", LocalDate.of(2027, 1, 1)).first().on.day.toString())
        assertEquals(emptyList<Unlock>(), coming("EIGEN", LocalDate.of(2027, 10, 1)))
    }

    @Test fun aReleaseIsComingUntilItsDayIsOver() {
        assertEquals(3, coming("ARB", LocalDate.of(2027, 1, 16)).size)
        assertEquals(2, coming("ARB", LocalDate.of(2027, 1, 17)).size)
    }

    @Test fun theCalendarGoesByDaysAndPutsAWholeMonthAfterThem() {
        val january = UnlockCalendar.coming(base.coins, LocalDate.of(2027, 1, 1))
            .filter { it.on.day.year == 2027 && it.on.day.monthValue == 1 }.map { it.coin.ticker }
        assertEquals(listOf("XRP", "ENA", "STRK", "ARB", "DBR", "XPL", "EIGEN"), january)
    }

    @Test fun whatIsReleasedEveryDayChangesWhenASchedulesEnds() {
        val drips = UnlockCalendar.drips(base.coins, today)
        assertEquals(listOf("ARB", "BERA", "INIT", "TIA", "TRUMP"), drips.map { it.coin.ticker })
        val trump = drips.last()
        assertEquals(904_109.0, trump.perDay, 0.0)
        assertEquals(
            listOf("2026-12-28", "2027-04-17", "2027-07-17", "2028-01-17"), trump.steps.map { it.from.toString() },
        )
        assertEquals(listOf(410_958.0, 205_479.0, 0.0), trump.steps.drop(1).map { it.perDay })
        assertEquals("2027-04-17", drips.first().until.toString())
        assertEquals(listOf(UnlockParty.FOUNDATION), drips.first().parties)
        assertEquals(emptyList<Drip>(), UnlockCalendar.drips(base.coins, LocalDate.of(2029, 4, 24)))
    }

    @Test fun aWordOfALaterBaseIsNoReasonToRefuseIt() {
        val later = UnlockBaseText.read(text.replace("\"company\"", "\"miners\"").replace("relocked", "somethingNew"))
        val ripple = later!!.coins.single { it.ticker == "XRP" }
        assertEquals(listOf(UnlockParty.OTHERS), ripple.groups.single().parties)
        assertEquals(emptyList<UnlockNote>(), ripple.notes)
    }

    @Test fun aBaseThatBreaksARuleIsRefusedWhole() {
        assertNotNull(UnlockBaseText.read(text))
        val wrong = listOf(
            "\"format\": 1" to "\"format\": 2",
            "\"2026-12-28\"" to "\"yesterday\"",
            "\"id\": \"ripple\"" to "\"id\": \"Ripple/../x\"",
            "\"amount\": 1000000000" to "\"amount\": -5",
            "\"2027-05-19\": 2125000000" to "\"2027-13-45\": 2125000000",
            "\"times\": 12" to "\"times\": 100000",
            "\"months\": 6" to "\"months\": 0",
            "\"months\": 6, \"times\": 6" to "\"months\": 400, \"times\": 7",
            "\"2027-05-19\": 2125000000" to "\"+999999999-12-31\": 2125000000",
            "\"2027-05-19\": 2125000000" to "\"1027-05-19\": 2125000000",
            "https://xrpl.org" to "http://xrpl.org",
            "https://gettrumpmemes.com/" to "https://user@gettrumpmemes.com/",
            "https://docs.celestia.org" to "javascript:alert(1)//",
            "\"until\": \"2028-02-06\"" to "\"until\": \"2020-02-06\"",
            "\"ticker\": \"XRP\"" to "\"ticker\": \"\"",
            "\"groups\": [" to "\"groups\": [], \"was\": [",
        )
        for ((was, now) in wrong) {
            assertTrue(was, was in text)
            assertNull(now, UnlockBaseText.read(text.replaceFirst(was, now)))
        }
        for (other in listOf("", "[]", "{}", "<html>")) assertNull(other, UnlockBaseText.read(other))
    }

    /** A few letters stand for hundreds of releases: a file within its size must not fill the memory. */
    @Test fun aBaseOfTooManyReleasesIsRefused() {
        val group = """{"to":["team"],"every":{"from":"2027-01-01","months":1,"times":400,"amount":1}}"""
        fun base(coins: Int) = List(coins) {
            """{"id":"coin-$it","ticker":"C$it","name":"Coin $it","source":"https://a.example/",""" +
                """"checked":"2026-12-28","groups":[${List(10) { group }.joinToString(",")}]}"""
        }.joinToString(",", """{"format":1,"checked":"2026-12-28","coins":[""", "]}")
        assertEquals(4_000, UnlockBaseText.read(base(1))!!.coins.single().groups.sumOf { it.releases.size })
        assertNotNull(UnlockBaseText.read(base(5)))
        assertNull(UnlockBaseText.read(base(6)))
    }
}
