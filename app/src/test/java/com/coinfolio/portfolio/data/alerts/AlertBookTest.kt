package com.coinfolio.portfolio.data.alerts

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The alerts set on this phone: only a draft that makes an alert is set, the book comes back from its text as it was
 * written (version 1), a check keeps what changed and writes nothing when nothing did.
 */
class AlertBookTest {
    /** A store kept in memory, counting its writes. */
    private class Memory(var text: String? = null) : AlertBook.Store {
        var writes = 0

        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
            writes++
        }
    }

    /** A market where bitcoin costs [btc] dollars and the portfolio is worth [value] dollars. */
    private class Market(val btc: Double?, val value: Double?) : AlertMarket {
        override fun price(coin: String, currency: String) = if (coin == "bitcoin" && currency == "USD") btc else null

        override fun dayMove(coin: String): Double? = null

        override fun portfolio() = value
    }

    private fun draft(kind: AlertKind, threshold: Double, coin: String? = "bitcoin", currency: String = "USD") =
        AlertBook.Draft(kind, coin, threshold, currency)

    private fun added(
        book: AlertBook,
        draft: AlertBook.Draft,
        value: Double? = null,
        held: Map<String, Double>? = null,
    ) = (book.add(draft, NOW, value, held) as AlertBook.Add.Added).alert

    @Test fun eachKindIsSetAsItsDraftSays() {
        val book = AlertBook(Memory())

        val set = listOf(
            added(book, draft(AlertKind.PRICE_ABOVE, 100_000.0)),
            added(book, draft(AlertKind.PRICE_BELOW, 0.25, "dogecoin", "EUR")),
            added(book, draft(AlertKind.DAY_MOVE, 7.5, "ethereum", "EUR")),
            added(book, draft(AlertKind.DRAWDOWN, 15.0, "bitcoin", "EUR"), value = 12_500.0),
        )

        assertEquals(
            listOf(
                PriceAlert("1", AlertKind.PRICE_ABOVE, "bitcoin", 100_000.0, "USD", NOW),
                PriceAlert("2", AlertKind.PRICE_BELOW, "dogecoin", 0.25, "EUR", NOW),
                // A move in percent is not in a currency; a drawdown has no coin and starts from the value then.
                PriceAlert("3", AlertKind.DAY_MOVE, "ethereum", 7.5, "USD", NOW),
                PriceAlert("4", AlertKind.DRAWDOWN, null, 15.0, "USD", NOW, peak = 12_500.0),
            ),
            set,
        )
        assertEquals(set, book.alerts())
    }

    @Test fun aDrawdownSetWithoutAKnownValueHasNoPeakYet() {
        val book = AlertBook(Memory())

        assertEquals(null, added(book, draft(AlertKind.DRAWDOWN, 15.0, null), value = null).peak)
        assertEquals(null, added(book, draft(AlertKind.DRAWDOWN, 15.0, null), value = 0.0).peak)
        assertEquals(null, added(book, draft(AlertKind.DRAWDOWN, 15.0, null), value = Double.NaN).peak)
    }

    @Test fun aDraftThatMakesNoAlertIsNotSet() {
        val store = Memory()
        val book = AlertBook(store)
        val invalid = listOf(
            draft(AlertKind.PRICE_ABOVE, 100.0, coin = null),
            draft(AlertKind.PRICE_ABOVE, 100.0, coin = "Bitcoin"),
            draft(AlertKind.PRICE_ABOVE, 100.0, coin = ""),
            draft(AlertKind.DAY_MOVE, 5.0, coin = null),
            draft(AlertKind.PRICE_ABOVE, 100.0, currency = "usd"),
            draft(AlertKind.PRICE_BELOW, 100.0, currency = "US"),
            draft(AlertKind.PRICE_ABOVE, 0.0),
            draft(AlertKind.PRICE_BELOW, -1.0),
            draft(AlertKind.PRICE_ABOVE, Double.NaN),
            draft(AlertKind.PRICE_ABOVE, Double.POSITIVE_INFINITY),
            draft(AlertKind.PRICE_ABOVE, AlertBook.MAX_PRICE * 2),
            draft(AlertKind.DAY_MOVE, 0.0),
            draft(AlertKind.DAY_MOVE, AlertBook.MAX_MOVE + 1),
            draft(AlertKind.DRAWDOWN, 0.0, coin = null),
            draft(AlertKind.DRAWDOWN, 100.0, coin = null),
            AlertBook.Draft(AlertKind.PRICE_ABOVE, "bitcoin", 100.0, "USD", "B".repeat(AlertBook.MAX_SYMBOL + 1)),
        )

        for (d in invalid) assertEquals("$d", AlertBook.Add.Invalid, book.add(d, NOW, 1000.0))

        assertEquals(emptyList<PriceAlert>(), book.alerts())
        assertEquals(0, store.writes)
    }

    /** The edges that are still alerts: the highest price, the largest move, a drawdown just short of all. */
    @Test fun theLimitsThemselvesAreAlerts() {
        val book = AlertBook(Memory())

        assertTrue(book.add(draft(AlertKind.PRICE_ABOVE, AlertBook.MAX_PRICE), NOW, null) is AlertBook.Add.Added)
        assertTrue(book.add(draft(AlertKind.DAY_MOVE, AlertBook.MAX_MOVE), NOW, null) is AlertBook.Add.Added)
        assertTrue(book.add(draft(AlertKind.DRAWDOWN, 99.9, null), NOW, null) is AlertBook.Add.Added)
    }

    /** The ticker is kept trimmed for the notification; a drawdown is about no coin and keeps none. */
    @Test fun anAlertKeepsTheTickerOfItsCoin() {
        val book = AlertBook(Memory())
        val longest = "B".repeat(AlertBook.MAX_SYMBOL)

        val btc = added(book, AlertBook.Draft(AlertKind.PRICE_ABOVE, "bitcoin", 100.0, "USD", " BTC "))
        val long = added(book, AlertBook.Draft(AlertKind.PRICE_BELOW, "bitcoin", 100.0, "USD", " $longest "))
        val drawdown = added(book, AlertBook.Draft(AlertKind.DRAWDOWN, null, 10.0, "USD", "BTC"), value = 1000.0)

        assertEquals(listOf("BTC", longest, ""), listOf(btc.symbol, long.symbol, drawdown.symbol))
        assertEquals(book.alerts(), AlertBook(Memory(AlertBookText.encode(book.alerts()))).alerts())
    }

    /** A drawdown keeps the coins held when its peak was measured; without a peak, or for a price, there are none. */
    @Test fun aDrawdownKeepsTheCoinsHeldAtItsPeak() {
        val store = Memory()
        val book = AlertBook(store)
        val held = mapOf("bitcoin" to 0.5, "ethereum" to 2.0)

        val drawdown = added(book, draft(AlertKind.DRAWDOWN, 20.0, null), value = 36_000.0, held = held)
        val unknown = added(book, draft(AlertKind.DRAWDOWN, 20.0, null), value = null, held = held)
        val price = added(book, draft(AlertKind.PRICE_ABOVE, 100.0), value = 36_000.0, held = held)

        assertEquals(listOf(held, null, null), listOf(drawdown.held, unknown.held, price.held))
        val json = JSONObject(store.text).getJSONArray("alerts").getJSONObject(0).getJSONObject("held")
        assertEquals(held, json.keySet().associateWith { json.getDouble(it) })
        assertEquals(book.alerts(), AlertBook(Memory(store.text)).alerts())
    }

    @Test fun noMoreThanTheMostAlertsAreSet() {
        val book = AlertBook(Memory())
        repeat(AlertBook.MAX_ALERTS) { added(book, draft(AlertKind.PRICE_ABOVE, 1.0 + it)) }

        assertEquals(AlertBook.Add.TooMany, book.add(draft(AlertKind.PRICE_ABOVE, 1000.0), NOW, null))
        assertEquals(AlertBook.MAX_ALERTS, book.alerts().size)
    }

    /** A removed alert's id is not given again while a later one is set: ids only grow. */
    @Test fun anAlertIsRemovedAndTheNextOneGetsANewId() {
        val store = Memory()
        val book = AlertBook(store)
        val first = added(book, draft(AlertKind.PRICE_ABOVE, 1.0))
        val second = added(book, draft(AlertKind.PRICE_ABOVE, 2.0))

        book.remove(first.id)
        book.remove("missing")
        val third = added(book, draft(AlertKind.PRICE_ABOVE, 3.0))

        assertEquals(listOf(second, third), book.alerts())
        assertEquals("3", third.id)
        assertEquals("Two adds, one removal, one add", 4, store.writes)
        assertEquals(listOf(second, third), AlertBook(Memory(store.text)).alerts())
    }

    @Test fun aCheckKeepsWhatChangedAndWritesNothingWhenNothingDid() {
        val store = Memory()
        val book = AlertBook(store)
        val above = added(book, draft(AlertKind.PRICE_ABOVE, 100_000.0))
        val drawdown = added(book, draft(AlertKind.DRAWDOWN, 20.0, null), value = 1000.0)

        val quiet = book.check(Market(btc = 90_000.0, value = 900.0), NOW + 1)
        val writes = store.writes
        val fired = book.check(Market(btc = 101_000.0, value = 1100.0), NOW + 2)

        assertEquals(listOf(AlertCheck(above, false, 90_000.0), AlertCheck(drawdown, false, 10.0)), quiet)
        assertEquals("Nothing changed, nothing written", 2, writes)
        val after = listOf(above.copy(firedAt = NOW + 2), drawdown.copy(peak = 1100.0))
        assertEquals(after, fired.map { it.alert })
        assertEquals(listOf(true, false), fired.map { it.fired })
        assertEquals(after, book.alerts())
        assertEquals(after, AlertBook(Memory(store.text)).alerts())
    }

    @Test fun anotherAccountForgetsEveryAlert() {
        val store = Memory()
        val book = AlertBook(store)
        added(book, draft(AlertKind.PRICE_ABOVE, 1.0))

        book.forgetAll()
        book.forgetAll()

        assertEquals(emptyList<PriceAlert>(), book.alerts())
        assertEquals(emptyList<PriceAlert>(), AlertBook(Memory(store.text)).alerts())
        assertEquals("One add, one forgetting", 2, store.writes)
    }

    /** Version 1, as this version writes it; a field that is not there is left out, not written as null. */
    @Test fun theBookIsWrittenAsVersionOne() {
        val store = Memory()
        val book = AlertBook(store)
        added(book, draft(AlertKind.DRAWDOWN, 20.0, null), value = 1000.0)
        book.check(Market(btc = null, value = 700.0), NOW + 1)

        val json = JSONObject(store.text)

        assertEquals(1, json.getInt("version"))
        val alert = json.getJSONArray("alerts").getJSONObject(0)
        assertEquals(
            setOf("id", "kind", "threshold", "currency", "createdAt", "peak", "firedAt"),
            alert.keySet(),
        )
        assertEquals("DRAWDOWN", alert.getString("kind"))
        assertEquals(NOW + 1, alert.getLong("firedAt"))

        book.add(AlertBook.Draft(AlertKind.PRICE_ABOVE, "bitcoin", 100.0, "USD", "BTC"), NOW, null)
        assertEquals("BTC", JSONObject(store.text).getJSONArray("alerts").getJSONObject(1).getString("symbol"))
    }

    /** No text, a damaged text, another version: no alerts, which the user can set again. */
    @Test fun aTextThatCannotBeReadIsNoAlerts() {
        val later = """{"version":2,"alerts":[""" +
            """{"id":"1","kind":"PRICE_BELOW","coin":"bitcoin","threshold":1,"currency":"USD","createdAt":5}]}"""
        for (text in listOf(null, "", "{", "[]", later, """{"version":1}""")) {
            assertEquals("$text", emptyList<PriceAlert>(), AlertBook(Memory(text)).alerts())
        }
    }

    /** An alert of a kind a later version adds is left out; the others are read. */
    @Test fun anAlertOfAnUnknownKindIsLeftOut() {
        val text = """{"version":1,"alerts":[""" +
            """{"id":"1","kind":"VOLUME_SPIKE","coin":"bitcoin","threshold":3,"currency":"USD","createdAt":5},""" +
            """{"id":"2","kind":"PRICE_BELOW","coin":"bitcoin","threshold":40000.5,"currency":"USD","createdAt":5}""" +
            "]}"

        assertEquals(
            listOf(PriceAlert("2", AlertKind.PRICE_BELOW, "bitcoin", 40_000.5, "USD", 5)),
            AlertBook(Memory(text)).alerts(),
        )
    }

    private companion object {
        const val NOW = 1_765_641_600_000L
    }
}
