package com.coinfolio.portfolio.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The portfolio an exchange is counted in, kept on the phone next to its last balances. An exchange connected by an
 * earlier version has none: it takes the portfolio open when the app first asks, and its balances stay as they were.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeBooksTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private val store = context.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)

    /**
     * [exchange] as an earlier version left it connected: a sealed key, and its last balances (a quarter of a
     * bitcoin at 60 000 and 100 USDT), with no portfolio.
     */
    private fun connectedBefore(exchange: String) {
        context.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "sealed").commit()
        val balances = JSONArray()
            .put(JSONObject().put("asset", "BTC").put("quantity", 0.25).put("price", 60000.0))
            .put(JSONObject().put("asset", "USDT").put("quantity", 100.0).put("price", 1.0))
        store.edit().putString(
            "snapshot/$exchange",
            JSONObject().put("at", 1_770_000_000_000L).put("balances", balances).toString(),
        ).commit()
    }

    /** Old data, the new version, the same sums: the exchange takes the open portfolio and holds what it held. */
    @Test fun anExchangeConnectedBeforeIsCountedInThePortfolioOpenWhenFirstAsked() {
        connectedBefore(Exchanges.BINANCE)
        val before = store.getString("snapshot/binance", null)
        assertFalse(Exchanges.hasBook(context, Exchanges.BINANCE))
        assertFalse("In no portfolio yet", Exchanges.countedIn(context, Exchanges.BINANCE, null))
        assertFalse(Exchanges.countedIn(context, Exchanges.BINANCE, "b1"))

        Exchanges.adopt(context, "b1")

        assertTrue(Exchanges.hasBook(context, Exchanges.BINANCE))
        assertEquals("b1", Exchanges.book(context, Exchanges.BINANCE))
        assertTrue(Exchanges.countedIn(context, Exchanges.BINANCE, "b1"))
        assertFalse("Not in the main portfolio too", Exchanges.countedIn(context, Exchanges.BINANCE, null))
        assertFalse(Exchanges.countedIn(context, Exchanges.BINANCE, "b2"))
        assertEquals("Its balances are as they were", before, store.getString("snapshot/binance", null))
        val held = Exchanges.last(context, Exchanges.BINANCE)!!
        assertEquals(1_770_000_000_000L, held.at)
        assertEquals(15_100.0, held.total, 0.0)
        assertEquals(listOf("BTC", "USDT"), held.balances.map { it.asset })
    }

    /** Opening another portfolio later moves nothing: only an exchange without a portfolio is given one. */
    @Test fun anExchangeThatHasAPortfolioKeepsIt() {
        connectedBefore(Exchanges.BINANCE)
        connectedBefore(Exchanges.OKX)
        Exchanges.setBook(context, Exchanges.OKX, "b1")

        Exchanges.adopt(context, null)
        Exchanges.adopt(context, "b2")

        assertEquals("b1", Exchanges.book(context, Exchanges.OKX))
        assertTrue(Exchanges.countedIn(context, Exchanges.OKX, "b1"))
        assertTrue("Binance took the first portfolio that asked: the main one",
            Exchanges.countedIn(context, Exchanges.BINANCE, null))
        assertFalse(Exchanges.countedIn(context, Exchanges.BINANCE, "b2"))
    }

    /** The main portfolio has no id, and is still a portfolio an exchange is counted in. */
    @Test fun theMainPortfolioIsAPortfolioAsAnyOther() {
        connectedBefore(Exchanges.KRAKEN)

        Exchanges.setBook(context, Exchanges.KRAKEN, null)

        assertTrue(Exchanges.hasBook(context, Exchanges.KRAKEN))
        assertNull(Exchanges.book(context, Exchanges.KRAKEN))
        assertTrue(Exchanges.countedIn(context, Exchanges.KRAKEN, null))
        assertFalse(Exchanges.countedIn(context, Exchanges.KRAKEN, "b1"))
        assertEquals("", store.getString("book/kraken", null))
    }

    @Test fun anExchangeIsMovedToAnotherPortfolio() {
        connectedBefore(Exchanges.BYBIT)
        Exchanges.setBook(context, Exchanges.BYBIT, "b1")

        Exchanges.setBook(context, Exchanges.BYBIT, "b2")

        assertFalse(Exchanges.countedIn(context, Exchanges.BYBIT, "b1"))
        assertTrue(Exchanges.countedIn(context, Exchanges.BYBIT, "b2"))
    }

    @Test fun anExchangeNotConnectedIsCountedNowhereAndGivenNoPortfolio() {
        Exchanges.adopt(context, "b1")

        for (exchange in Exchanges.ALL) {
            assertFalse(exchange, Exchanges.hasBook(context, exchange))
            assertFalse(exchange, Exchanges.countedIn(context, exchange, "b1"))
            assertFalse(exchange, Exchanges.countedIn(context, exchange, null))
        }
        // A portfolio left over without a key counts nothing either.
        Exchanges.setBook(context, Exchanges.COINBASE, "b1")
        assertFalse(Exchanges.countedIn(context, Exchanges.COINBASE, "b1"))
    }

    /**
     * A portfolio deleted (here or on another phone) leaves its exchange without one: the portfolio open next takes
     * it. The main portfolio cannot be deleted, and the portfolios still there keep theirs.
     */
    @Test fun anExchangeOfADeletedPortfolioIsTakenByTheOpenOne() {
        for (exchange in listOf(Exchanges.BINANCE, Exchanges.OKX, Exchanges.KRAKEN)) connectedBefore(exchange)
        Exchanges.setBook(context, Exchanges.BINANCE, "gone")
        Exchanges.setBook(context, Exchanges.OKX, "b1")
        Exchanges.setBook(context, Exchanges.KRAKEN, null)

        Exchanges.keepBooks(context, listOf("b1", "b2"))

        assertFalse(Exchanges.hasBook(context, Exchanges.BINANCE))
        assertFalse(Exchanges.countedIn(context, Exchanges.BINANCE, "gone"))
        assertTrue(Exchanges.countedIn(context, Exchanges.OKX, "b1"))
        assertTrue(Exchanges.countedIn(context, Exchanges.KRAKEN, null))
        assertEquals(15_100.0, Exchanges.last(context, Exchanges.BINANCE)!!.total, 0.0)
        Exchanges.adopt(context, "b2")
        assertTrue(Exchanges.countedIn(context, Exchanges.BINANCE, "b2"))
        assertTrue("The others stay where they were", Exchanges.countedIn(context, Exchanges.OKX, "b1"))
        // With no portfolio left but the main one, only the main one's exchange keeps its place.
        Exchanges.keepBooks(context, emptyList())
        assertFalse(Exchanges.hasBook(context, Exchanges.BINANCE))
        assertFalse(Exchanges.hasBook(context, Exchanges.OKX))
        assertTrue(Exchanges.countedIn(context, Exchanges.KRAKEN, null))
    }

    /** What a portfolio's exchanges hold: those counted in it, one after another, as each was last read. */
    @Test fun aPortfolioHoldsWhatItsExchangesHeldWhenLastRead() {
        for (exchange in listOf(Exchanges.OKX, Exchanges.BINANCE, Exchanges.KRAKEN)) connectedBefore(exchange)
        Exchanges.setBook(context, Exchanges.BINANCE, null)
        Exchanges.setBook(context, Exchanges.OKX, null)
        Exchanges.setBook(context, Exchanges.KRAKEN, "b1")

        val main = Exchanges.heldIn(context, null)

        assertEquals(listOf("binance", "binance", "okx", "okx"), main.map { it.exchange })
        assertEquals(listOf("BTC", "USDT", "BTC", "USDT"), main.map { it.ticker })
        assertEquals(listOf(0.25, 100.0, 0.25, 100.0), main.map { it.quantity })
        assertEquals(30_200.0, main.sumOf { it.value!! }, 0.0)
        assertEquals(listOf("kraken", "kraken"), Exchanges.heldIn(context, "b1").map { it.exchange })
        assertEquals("No exchange is counted there", 0, Exchanges.heldIn(context, "b2").size)
        // Connected and not read yet: it holds nothing known.
        store.edit().remove("snapshot/okx").commit()
        assertEquals(listOf("binance", "binance"), Exchanges.heldIn(context, null).map { it.exchange })
        // Disconnected: gone from its portfolio.
        Exchanges.disconnect(context, Exchanges.BINANCE)
        assertEquals(0, Exchanges.heldIn(context, null).size)
    }

    /** What each portfolio's exchanges are worth: every connected exchange once, in the portfolio it is counted in. */
    @Test fun eachExchangeIsWorthItsBalancesInItsPortfolioAlone() {
        for (exchange in listOf(Exchanges.OKX, Exchanges.BINANCE, Exchanges.KRAKEN, Exchanges.BYBIT)) {
            connectedBefore(exchange)
        }
        Exchanges.setBook(context, Exchanges.BINANCE, null)
        Exchanges.setBook(context, Exchanges.OKX, null)
        Exchanges.setBook(context, Exchanges.KRAKEN, "b1")

        // Bybit has no portfolio yet: it is in no sum until a portfolio takes it.
        assertEquals(mapOf(null to 30_200.0, "b1" to 15_100.0), Exchanges.worthByBook(context))
        Exchanges.adopt(context, "b1")
        assertEquals(mapOf(null to 30_200.0, "b1" to 30_200.0), Exchanges.worthByBook(context))
        assertEquals("Four exchanges, each once", 4 * 15_100.0, Exchanges.worthByBook(context).values.sum(), 0.0)
        // Connected and not read yet: worth nothing known.
        store.edit().remove("snapshot/okx").commit()
        assertEquals(mapOf(null to 15_100.0, "b1" to 30_200.0), Exchanges.worthByBook(context))
        // Disconnected: gone from its portfolio.
        Exchanges.disconnect(context, Exchanges.KRAKEN)
        assertEquals(mapOf(null to 15_100.0, "b1" to 15_100.0), Exchanges.worthByBook(context))
        Exchanges.clearAll(context)
        assertEquals(emptyMap<String?, Double>(), Exchanges.worthByBook(context))
    }

    /** Disconnected and connected again, the exchange is as one never counted: the next portfolio takes it. */
    @Test fun disconnectingForgetsThePortfolio() {
        connectedBefore(Exchanges.BINANCE)
        Exchanges.setBook(context, Exchanges.BINANCE, "b1")

        Exchanges.disconnect(context, Exchanges.BINANCE)

        assertFalse(Exchanges.hasBook(context, Exchanges.BINANCE))
        assertNull(Exchanges.last(context, Exchanges.BINANCE))
        connectedBefore(Exchanges.BINANCE)
        assertFalse(Exchanges.countedIn(context, Exchanges.BINANCE, "b1"))
        Exchanges.adopt(context, null)
        assertTrue(Exchanges.countedIn(context, Exchanges.BINANCE, null))
    }

    /** Sign-out: the next person on this phone finds no exchange, and no portfolio of one. */
    @Test fun signingOutForgetsThePortfolios() {
        connectedBefore(Exchanges.BINANCE)
        connectedBefore(Exchanges.OKX)
        Exchanges.setBook(context, Exchanges.BINANCE, null)
        Exchanges.setBook(context, Exchanges.OKX, "b1")

        Exchanges.clearAll(context)

        assertEquals(emptySet<String>(), store.all.keys)
    }
}
