package com.coinfolio.portfolio.data.unlocks

import com.coinfolio.portfolio.data.CoinGeckoClient
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** When the schedules and the figures are asked for, and which of them are believed. */
class UnlockBookTest {
    @get:Rule val folder = TemporaryFolder()

    private class Sources(private val text: String) : UnlockSources {
        var site: () -> String = { throw IOException("offline") }
        var market: (Set<String>) -> CoinGeckoClient.MarketSnapshot? = { null }
        var siteAsked = 0
        val asked = mutableListOf<Set<String>>()

        override fun own() = text

        override fun site(): String {
            siteAsked++
            return site.invoke()
        }

        override fun market(ids: Set<String>): CoinGeckoClient.MarketSnapshot? {
            asked += ids
            return market.invoke(ids)
        }
    }

    private var now = 1_798_000_000_000L
    private val sources = Sources(base("2026-12-28", 100))
    private val kept by lazy { File(folder.root, "unlocks.json") }

    private fun book() = UnlockBook(sources, kept, Dispatchers.Unconfined) { now }

    private fun UnlockBook.ask() = runBlocking { read() }

    private fun UnlockBook.amount() = state.value.base.coins.single().groups.single().releases.single().amount

    @Test fun theSitesBaseIsTakenAndKeptUnlessItIsOlder() {
        val book = book()
        assertEquals(100.0, book.amount(), 0.0)
        sources.site = { base("2027-02-01", 150) }
        book.ask()
        assertEquals(150.0, book.amount(), 0.0)
        assertEquals("the app started again", 150.0, book().amount(), 0.0)

        now += DAY
        sources.site = { base("2026-11-01", 7) }
        val again = book()
        again.ask()
        assertEquals("an older one changes nothing", 150.0, again.amount(), 0.0)
        assertEquals("nor at the next start", 100.0, book().amount(), 0.0)
    }

    @Test fun whatIsNoBaseChangesNothing() {
        val book = book()
        for (answer in listOf("<html>404</html>", "{\"format\": 9}", "")) {
            now += DAY
            sources.site = { answer }
            book.ask()
            assertEquals(100.0, book.amount(), 0.0)
        }
        assertFalse(kept.exists())
    }

    @Test fun theSiteIsAskedOnceADayAndAnHourAfterAFailure() {
        val book = book()
        book.ask()
        now += HOUR - 1
        book.ask()
        assertEquals(1, sources.siteAsked)
        now += 1
        sources.site = { base("2026-12-28", 100) }
        book.ask()
        assertEquals(2, sources.siteAsked)
        now += DAY - 1
        runBlocking { book().renewBase() }
        assertEquals("the day is counted over a new start too", 2, sources.siteAsked)
        now += 1
        runBlocking { book().renewBase() }
        assertEquals(3, sources.siteAsked)
        assertEquals("the base alone was asked for", 3, sources.asked.size)
    }

    @Test fun theFiguresAreOfAllTheCoinsAndAFailureKeepsThem() {
        val book = book()
        assertTrue(book.stale())
        sources.market = { snapshot(mapOf("ripple" to 2.5), mapOf("ripple" to 60e9)) }
        book.ask()
        assertEquals(setOf("ripple"), sources.asked.single())
        assertFalse(book.stale())
        assertEquals(2.5, book.figure().price!!, 0.0)
        assertEquals(60e9, book.figure().supply!!, 0.0)

        now += TEN_MINUTES
        assertTrue(book.stale())
        sources.market = { throw IOException("offline") }
        book.ask()
        assertEquals(2.5, book.figure().price!!, 0.0)
        sources.market = { snapshot(mapOf("ripple" to 3.0), emptyMap()) }
        book.ask()
        assertEquals("a price without the supply", 3.0, book.figure().price!!, 0.0)
        assertEquals(60e9, book.figure().supply!!, 0.0)
    }

    @Test fun withoutAnswersThereAreNoFigures() {
        val book = book()
        book.ask()
        assertNull(book.state.value.figures["ripple"])
    }

    private fun UnlockBook.figure() = state.value.figures.getValue("ripple")

    private fun snapshot(prices: Map<String, Double>, supplies: Map<String, Double>) =
        CoinGeckoClient.MarketSnapshot(prices, emptyMap(), emptyMap(), emptyMap(), emptyMap(), supplies)

    private companion object {
        const val TEN_MINUTES = 600_000L
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR

        fun base(checked: String, amount: Int) = """{"format": 1, "checked": "$checked", "coins": [{
            "id": "ripple", "ticker": "XRP", "name": "XRP", "source": "https://xrpl.org/", "checked": "$checked",
            "groups": [{"to": ["company"], "on": {"2027-01-01": $amount}}]}]}"""
    }
}
