package com.coinfolio.portfolio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What is kept of an exchange's past as its balances and trades are read: a sighting holds only what changed, a trade
 * is kept once, and trades are asked for again only when there is a reason to.
 */
class ExchangeHistoryTest {
    private fun balance(asset: String, quantity: Double, price: Double? = null) =
        Exchanges.Balance(asset, quantity, price)

    private fun said(sighting: Sighting) = "${sighting.at}: " + sighting.changed.entries.joinToString {
        "${it.key} ${it.value.quantity} at ${it.value.price}"
    }

    private fun trade(id: String) = ExchangeTrade(id, 5, "BTC", "USDT", TradeFill(true, 1.0, 2.0), null)

    @Test fun theFirstSightingHoldsAllThereIs() {
        val history = ExchangeHistory().saw(100, listOf(balance("BTC", 0.5, 60_000.0), balance("PEPE", 9.0)))

        assertEquals(listOf("100: BTC 0.5 at 60000.0, PEPE 9.0 at null"), history.sightings.map(::said))
        assertEquals(mapOf("BTC" to 0.5, "PEPE" to 9.0), history.held())
    }

    @Test fun aLaterSightingHoldsOnlyWhatChanged() {
        val first = ExchangeHistory().saw(100, listOf(balance("BTC", 0.5, 60_000.0), balance("ETH", 2.0, 3_000.0)))

        // ETH is as it was (its price is not what is watched), BTC grew, SOL came.
        val second = first.saw(200, listOf(balance("BTC", 0.7, 61_000.0), balance("ETH", 2.0, 3_100.0),
            balance("SOL", 4.0, 150.0)))

        assertEquals("100: BTC 0.5 at 60000.0, ETH 2.0 at 3000.0", said(second.sightings[0]))
        assertEquals("200: BTC 0.7 at 61000.0, SOL 4.0 at 150.0", said(second.sightings[1]))
        assertEquals(mapOf("BTC" to 0.7, "ETH" to 2.0, "SOL" to 4.0), second.held())
    }

    @Test fun anAssetThatIsGoneIsSeenAsNone() {
        val first = ExchangeHistory().saw(100, listOf(balance("BTC", 0.5, 60_000.0), balance("ETH", 2.0, 3_000.0)))

        val second = first.saw(200, listOf(balance("ETH", 2.0, 3_000.0), balance("BTC", 0.0, 60_000.0)))
        val third = second.saw(300, listOf(balance("BTC", 0.5, 60_000.0)))

        assertEquals("200: BTC 0.0 at null", said(second.sightings[1]))
        assertEquals(mapOf("ETH" to 2.0), second.held())
        assertEquals("300: BTC 0.5 at 60000.0, ETH 0.0 at null", said(third.sightings[2]))
        assertEquals(mapOf("BTC" to 0.5), third.held())
        assertEquals("Every asset ever held", setOf("BTC", "ETH"), third.assets())
    }

    @Test fun nothingChangedIsNoSightingButIsWhenItWasSeen() {
        val first = ExchangeHistory().saw(100, listOf(balance("BTC", 0.5, 60_000.0)))

        val second = first.saw(200, listOf(balance("BTC", 0.5, 70_000.0), balance("DUST", 0.0)))

        assertSame(first.sightings, second.sightings)
        assertEquals(100, first.seenAt)
        assertEquals(200, second.seenAt)
        val empty = ExchangeHistory().saw(300, emptyList())
        assertEquals("An exchange with nothing is seen to hold nothing", 0, empty.sightings.size)
        assertEquals(300, empty.seenAt)
    }

    @Test fun aTradeIsKeptOnceInTheOrderRead() {
        val seen = ExchangeHistory().saw(100, listOf(balance("BTC", 0.5)))
        val first = seen.read(TradePage(listOf(trade("a"), trade("b")), "one", true), 300)

        val second = first.read(TradePage(listOf(trade("b"), trade("c"), trade("c")), "two", false), 400)

        assertEquals(listOf("a", "b", "c"), second.trades.map { it.id })
        assertEquals("What it was seen to hold stays", seen.sightings, second.sightings)
        assertEquals(100, second.seenAt)
        assertEquals("one", first.reading.cursor)
        assertTrue(first.reading.more)
        assertEquals("Half-way is not caught up", 0, first.reading.caughtUp)
        assertEquals("two", second.reading.cursor)
        assertFalse(second.reading.more)
        assertEquals(400, second.reading.caughtUp)
    }

    @Test fun tradesAreAskedForWhenThereIsAReason() {
        val never = ExchangeHistory().saw(NOW - HOUR, listOf(balance("BTC", 0.5)))
        assertTrue("Never read", never.wantsReading(NOW))

        val halfWay = never.read(TradePage(emptyList(), "one", true), NOW - 1)
        assertTrue("Stopped half-way", halfWay.wantsReading(NOW))

        val caughtUp = halfWay.read(TradePage(emptyList(), "two", false), NOW - HOUR)
        assertFalse("Nothing changed since", caughtUp.wantsReading(NOW))
        assertFalse(caughtUp.wantsReading(NOW + 5 * HOUR - 1))
        assertTrue("Long ago", caughtUp.wantsReading(NOW + 5 * HOUR + 1))

        val again = caughtUp.read(TradePage(emptyList(), "three", true), NOW)
        assertEquals("It caught up when it last did", NOW - HOUR, again.reading.caughtUp)
        assertTrue("A later reading stopped half-way goes on", again.wantsReading(NOW + 1))
    }

    @Test fun aChangeOfBalancesIsLookedIntoAfterARest() {
        val caughtUp = ExchangeHistory().saw(NOW - HOUR, listOf(balance("BTC", 0.5)))
            .read(TradePage(emptyList(), "", false), NOW)

        val changed = caughtUp.saw(NOW + MINUTE, listOf(balance("BTC", 0.6)))

        assertFalse("A sighting older than the reading is no reason", caughtUp.wantsReading(NOW + 11 * MINUTE))
        assertFalse("Read a moment ago", changed.wantsReading(NOW + 10 * MINUTE))
        assertTrue(changed.wantsReading(NOW + 10 * MINUTE + 1))
    }

    private fun transfer(id: String) =
        ExchangeTransfer(id, 5, true, "BTC", 1.0, TransferMark(null, null))

    @Test fun aTransferIsKeptOnceBesideTheTrades() {
        val before = ExchangeHistory().saw(100, listOf(balance("BTC", 0.5)))
            .read(TradePage(listOf(trade("a")), "trades", false), 200)
        val first = before.moved(TransferPage(listOf(transfer("in:1"), transfer("out:1")), "one", true), 300)

        val second = first.moved(TransferPage(listOf(transfer("out:1"), transfer("in:2")), "two", false), 400)

        assertEquals(listOf("in:1", "out:1", "in:2"), second.transfers.map { it.id })
        assertEquals("Half-way is not caught up", 0, first.moving.caughtUp)
        assertTrue(first.moving.more)
        assertEquals("two", second.moving.cursor)
        assertEquals(400, second.moving.caughtUp)
        assertEquals("The trades' reading is another", "trades", second.reading.cursor)
        assertEquals(200, second.reading.caughtUp)

        val seen = second.saw(500, listOf(balance("BTC", 0.7)))
        val later = seen.read(TradePage(listOf(trade("b")), "more", false), 600)
        assertEquals("What comes later leaves them", listOf("in:1", "out:1", "in:2"), later.transfers.map { it.id })
        assertEquals("two", later.moving.cursor)
        val all = later.moved(TransferPage(emptyList(), "", false), 700)
        assertEquals("And they leave the rest", listOf("a", "b"), all.trades.map { it.id })
        assertEquals(listOf(100L, 500L), all.sightings.map { it.at })
        assertEquals(500, all.seenAt)
    }

    @Test fun transfersAreAskedForWhenThereIsAReason() {
        val never = ExchangeHistory().saw(NOW - HOUR, listOf(balance("BTC", 0.5)))
            .read(TradePage(emptyList(), "", false), NOW)
        assertTrue("Never read, though the trades were", never.wantsTransfers(NOW))

        val caughtUp = never.moved(TransferPage(emptyList(), "", false), NOW)
        assertFalse(caughtUp.wantsTransfers(NOW + 6 * HOUR))
        assertTrue("Long ago", caughtUp.wantsTransfers(NOW + 6 * HOUR + 1))
        val changed = caughtUp.saw(NOW + MINUTE, listOf(balance("BTC", 0.6)))
        assertFalse("Read a moment ago", changed.wantsTransfers(NOW + 10 * MINUTE))
        assertTrue("The balances changed since", changed.wantsTransfers(NOW + 10 * MINUTE + 1))

        val underWay = never.moved(TransferPage(emptyList(), "", false, underWay = true), NOW)
        assertFalse(underWay.wantsTransfers(NOW + 10 * MINUTE))
        assertTrue("One is under way: asked again soon", underWay.wantsTransfers(NOW + 10 * MINUTE + 1))
        val over = underWay.moved(TransferPage(emptyList(), "", false), NOW + 11 * MINUTE)
        assertFalse(over.wantsTransfers(NOW + 2 * HOUR))
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val NOW = 1_800_000_000_000L
    }
}
