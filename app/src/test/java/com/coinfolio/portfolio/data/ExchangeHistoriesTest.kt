package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.AppLanguage
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The histories of the connected exchanges on the phone: what a reading of balances and a reading of trades add to
 * them, when the exchange is asked for trades and when it is left alone, how a long history is read with pauses, and
 * that nothing of an exchange stays once its key is gone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeHistoriesTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private var now = NOW

    /** The readings asked of the exchange: the cursor and the assets each was asked with. */
    private val asked = mutableListOf<String>()

    /** What the exchange answers, one page a reading; an empty last page ever after. */
    private val pages = ArrayDeque<TradePage>()
    private var refusal: IOException? = null

    private val source = object : TradeSource {
        override fun trades(cursor: String, held: Set<String>): TradePage {
            asked += "$cursor $held"
            refusal?.let { throw it }
            return pages.removeFirstOrNull() ?: TradePage(emptyList(), cursor, false)
        }
    }

    @Before fun connected() {
        AppLanguage.use(false)
        ExchangeHistories.clock = { now }
        key(Exchanges.BINANCE)
    }

    @After fun restore() {
        ExchangeHistories.clock = System::currentTimeMillis
        for (exchange in Exchanges.ALL) Exchanges.disconnect(context, exchange)
    }

    /** A key as the tests keep one: enough for the exchange to count as connected. */
    private fun key(exchange: String) {
        context.getSharedPreferences("coinfolio_exchange_keys_v1", Context.MODE_PRIVATE).edit()
            .putString(exchange, "sealed").commit()
    }

    private fun snapshot(at: Long, vararg held: Pair<String, Double>, exchange: String = Exchanges.BINANCE) =
        Exchanges.Snapshot(exchange, at, held.map { Exchanges.Balance(it.first, it.second, 2.0) })

    private fun trade(id: String) = ExchangeTrade(id, 5, "BTC", "USDT", TradeFill(true, 1.0, 2.0), null)

    private fun read(exchange: String = Exchanges.BINANCE) = ExchangeHistories.readTrades(context, exchange) { source }

    private fun kept(exchange: String = Exchanges.BINANCE) = ExchangeHistories.of(context, exchange)

    @Test fun aReadingOfBalancesIsKeptWhenItShowsAChange() {
        ExchangeHistories.saw(context, snapshot(NOW, "BTC" to 0.5, "ETH" to 2.0))
        ExchangeHistories.saw(context, snapshot(NOW + 1, "BTC" to 0.5, "ETH" to 2.0))
        ExchangeHistories.saw(context, snapshot(NOW + 2, "BTC" to 0.5, "ETH" to 3.0))

        assertEquals(listOf(NOW, NOW + 2), kept().sightings.map { it.at })
        assertEquals(mapOf("BTC" to 0.5, "ETH" to 3.0), kept().held())
        ExchangeHistories.saw(context, snapshot(NOW + 9, "BTC" to 0.5, "ETH" to 3.0))
        assertEquals("When it was last read is kept though nothing changed", NOW + 9, kept().seenAt)
        assertEquals("Another exchange's history is its own", 0, kept(Exchanges.OKX).sightings.size)
    }

    @Test fun balancesReadFromTheExchangeAreSeenInItsHistory() {
        Exchanges.keep(context, snapshot(NOW, "BTC" to 0.5))
        Exchanges.keep(context, snapshot(NOW + 5, "BTC" to 0.8))

        assertEquals("The balances shown are the last read", NOW + 5, Exchanges.last(context, Exchanges.BINANCE)?.at)
        assertEquals(listOf(NOW, NOW + 5), kept().sightings.map { it.at })
        assertEquals(mapOf("BTC" to 0.8), kept().held())
    }

    @Test fun aReadingOfTradesKeepsWhatTheExchangeTold() {
        ExchangeHistories.saw(context, snapshot(NOW - 2, "BTC" to 0.5, "ETH" to 2.0))
        ExchangeHistories.saw(context, snapshot(NOW - 1, "BTC" to 0.5))
        pages += TradePage(listOf(trade("a"), trade("b")), "one", true)
        pages += TradePage(listOf(trade("b"), trade("c")), "two", false)

        assertTrue("There is more", read())
        now += 2_000
        assertFalse("Caught up", read())

        assertEquals("With every asset it ever held", listOf(" [BTC, ETH]", "one [BTC, ETH]"), asked)
        assertEquals(listOf("a", "b", "c"), kept().trades.map { it.id })
        assertEquals("two", kept().reading.cursor)
        assertEquals(NOW + 2_000, kept().reading.caughtUp)
        assertEquals("What it was seen to hold stays", 2, kept().sightings.size)
    }

    @Test fun theExchangeIsLeftAloneWhileThereIsNoReason() {
        ExchangeHistories.saw(context, snapshot(NOW - 1, "BTC" to 0.5))
        read()
        asked.clear()

        now += HOUR
        assertFalse(read())
        assertEquals("Nothing changed: not asked", emptyList<String>(), asked)

        ExchangeHistories.saw(context, snapshot(now, "BTC" to 0.7))
        now += HOUR
        read()
        assertEquals("What it holds changed: asked", 1, asked.size)
    }

    @Test fun anExchangeWhoseTradesTheAppCannotReadIsNotAsked() {
        var wanted = 0

        assertFalse(ExchangeHistories.readTrades(context, Exchanges.BINANCE) { wanted++; null })

        assertEquals("The source is looked for once a reading is wanted", 1, wanted)
        assertEquals(0L, kept().reading.caughtUp)
    }

    @Test fun aRefusalKeepsWhatWasKept() {
        pages += TradePage(listOf(trade("a")), "one", true)
        read()
        refusal = Exchanges.ExchangeException("Binance ограничила частоту запросов.")

        val thrown = runCatching { read() }.exceptionOrNull()

        assertEquals(refusal, thrown)
        assertEquals(listOf("a"), kept().trades.map { it.id })
        assertEquals("one", kept().reading.cursor)
    }

    @Test fun nothingIsKeptOfAnExchangeThatIsNotConnected() {
        ExchangeHistories.saw(context, snapshot(NOW, "BTC" to 0.5, exchange = Exchanges.OKX))
        pages += TradePage(listOf(trade("a")), "one", true)

        assertFalse(read(Exchanges.OKX))

        assertEquals(0, kept(Exchanges.OKX).sightings.size)
        assertEquals(0, kept(Exchanges.OKX).trades.size)
    }

    @Test fun disconnectingForgetsTheHistory() {
        key(Exchanges.OKX)
        for (exchange in listOf(Exchanges.BINANCE, Exchanges.OKX)) {
            ExchangeHistories.saw(context, snapshot(NOW, "BTC" to 0.5, exchange = exchange))
            pages += TradePage(listOf(trade("a")), "one", false)
            read(exchange)
        }

        Exchanges.disconnect(context, Exchanges.BINANCE)

        assertEquals(0, kept().trades.size)
        assertEquals(0, kept().sightings.size)
        assertEquals("", kept().reading.cursor)
        assertEquals("The other exchange's stays", 1, kept(Exchanges.OKX).trades.size)

        Exchanges.clearAll(context)

        assertEquals("Signing out forgets them all", 0, kept(Exchanges.OKX).trades.size)
        assertEquals(0, kept(Exchanges.OKX).sightings.size)
    }

    @Test fun aKeyGoneWhileTheExchangeAnswersLeavesNothingKept() {
        val leaving = object : TradeSource {
            override fun trades(cursor: String, held: Set<String>): TradePage {
                Exchanges.disconnect(context, Exchanges.BINANCE)
                return TradePage(listOf(trade("a")), "one", true)
            }
        }

        ExchangeHistories.readTrades(context, Exchanges.BINANCE) { leaving }

        assertEquals(0, kept().trades.size)
    }

    private fun transfer(id: String) = ExchangeTransfer(id, 5, true, "BTC", 1.0, TransferMark(null, null))

    /** Reads transfers from an exchange that answers with [page]; the cursors and times it was asked with. */
    private fun readTransfers(page: TransferPage, during: () -> Unit = {}): Pair<Boolean, List<String>> {
        val asked = mutableListOf<String>()
        val source = object : TransferSource {
            override fun transfers(cursor: String, now: Long): TransferPage {
                asked += "$cursor at $now"
                during()
                return page
            }
        }
        return ExchangeHistories.readTransfers(context, Exchanges.BINANCE) { source } to asked
    }

    @Test fun aReadingOfTransfersKeepsWhatTheExchangeTold() {
        ExchangeHistories.saw(context, snapshot(NOW - 1, "BTC" to 0.5))
        val before = ExchangeChanges.count.value

        val (more, first) = readTransfers(TransferPage(listOf(transfer("in:1")), "one", true))
        assertTrue(more)
        assertEquals("Half-way they count for nothing yet", before, ExchangeChanges.count.value)
        now += 7_000
        val (still, second) = readTransfers(TransferPage(listOf(transfer("in:2")), "two", false))

        assertFalse(still)
        assertEquals("What the exchanges add is worked out again", before + 1, ExchangeChanges.count.value)
        assertEquals(listOf(" at $NOW", "one at ${NOW + 7_000}"), first + second)
        assertEquals(listOf("in:1", "in:2"), kept().transfers.map { it.id })
        assertEquals(NOW + 7_000, kept().moving.caughtUp)
        val (_, again) = readTransfers(TransferPage(emptyList(), "x", true))
        assertEquals("No reason to ask again", emptyList<String>(), again)
        assertEquals("two", kept().moving.cursor)
    }

    @Test fun aReadingOfTransfersOvertakenByAnotherIsLeftOut() {
        val (more, _) = readTransfers(TransferPage(listOf(transfer("in:1")), "one", true)) {
            readTransfers(TransferPage(listOf(transfer("in:2")), "two", false))
        }

        assertFalse(more)
        assertEquals(listOf("in:2"), kept().transfers.map { it.id })
        assertEquals("two", kept().moving.cursor)
    }

    @Test fun transfersAreForgottenWithTheKey() {
        readTransfers(TransferPage(listOf(transfer("in:1")), "one", false))

        Exchanges.disconnect(context, Exchanges.BINANCE)

        assertEquals(0, kept().transfers.size)
        val (more, _) = readTransfers(TransferPage(listOf(transfer("in:1")), "one", true))
        assertFalse("Nothing is kept of an exchange that is not connected", more)
        val before = ExchangeChanges.count.value
        readTransfers(TransferPage(listOf(transfer("in:1")), "one", false))
        assertEquals("So there is nothing new to say", before, ExchangeChanges.count.value)
        assertEquals(0, kept().transfers.size)
        assertFalse(ExchangeHistories.readTransfers(context, Exchanges.BINANCE) { null })
    }

    @Test fun transfersAreReadAfterTheTradesWithLongerPauses() = runTest {
        val calls = mutableListOf<String>()
        val gateway = object : ExchangeGateway {
            override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) = Unit
            override fun refresh(context: Context, exchange: String) = Unit
            override fun readTrades(context: Context, exchange: String): Boolean {
                calls += "trades at ${testScheduler.currentTime}"
                throw Exchanges.ExchangeException("Нет права читать сделки.")
            }
            override fun readTransfers(context: Context, exchange: String): Boolean {
                calls += "transfers at ${testScheduler.currentTime}"
                return calls.size < 4
            }
        }

        ExchangeRepository(context, gateway, StandardTestDispatcher(testScheduler)).readTrades(Exchanges.BINANCE)

        assertEquals("A refusal of the trades does not keep the transfers from being read",
            listOf("trades at 0", "transfers at 0", "transfers at 7000", "transfers at 14000"), calls)
    }

    /** A gateway whose trades take [left] more readings, as the live one's do with a long history. */
    private inner class Gateway(var left: Int, val failure: Exception? = null) : ExchangeGateway {
        val calls = mutableListOf<String>()

        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
            calls += "connect $exchange"
        }

        override fun refresh(context: Context, exchange: String) {
            calls += "refresh $exchange"
        }

        override fun readTrades(context: Context, exchange: String): Boolean {
            calls += "trades $exchange"
            failure?.let { throw it }
            return --left > 0
        }
    }

    @Test fun aLongHistoryIsReadWithPausesBetweenReadings() = runTest {
        val gateway = Gateway(left = 3)
        val repository = ExchangeRepository(context, gateway, StandardTestDispatcher(testScheduler))

        val reading = launch { repository.readTrades(Exchanges.BINANCE) }
        testScheduler.runCurrent()
        assertEquals(1, gateway.calls.size)
        testScheduler.advanceTimeBy(1_999)
        testScheduler.runCurrent()
        assertEquals("Not before two seconds have passed", 1, gateway.calls.size)
        testScheduler.advanceTimeBy(1)
        testScheduler.runCurrent()
        assertEquals(2, gateway.calls.size)
        advanceUntilIdle()

        assertEquals(List(3) { "trades ${Exchanges.BINANCE}" }, gateway.calls)
        assertTrue(reading.isCompleted)
        assertEquals("Two pauses", 4_000L, testScheduler.currentTime)
    }

    @Test fun oneReadingOfAnExchangeAtATime() = runTest {
        val gateway = Gateway(left = 2)
        val repository = ExchangeRepository(context, gateway, StandardTestDispatcher(testScheduler))

        launch { repository.readTrades(Exchanges.BINANCE) }
        testScheduler.runCurrent()
        launch { repository.readTrades(Exchanges.BINANCE) }
        launch { repository.readTrades(Exchanges.OKX) }
        advanceUntilIdle()

        assertEquals(2, gateway.calls.count { it == "trades ${Exchanges.BINANCE}" })
        assertTrue("trades ${Exchanges.OKX}" in gateway.calls)

        gateway.left = 1
        repository.readTrades(Exchanges.BINANCE)
        assertEquals("Once it has ended, the exchange is read again", 3,
            gateway.calls.count { it == "trades ${Exchanges.BINANCE}" })
    }

    @Test fun tradesAreReadAfterTheBalancesAndSayNothing() = runTest {
        val gateway = Gateway(left = 2, failure = Exchanges.ExchangeException("Binance ограничила частоту запросов."))
        val repository = ExchangeRepository(context, gateway, StandardTestDispatcher(testScheduler))
        val said = mutableListOf<String?>()

        repository.refreshIn(this, Exchanges.BINANCE, { said += it }, { said += "ended" })
        val key = Exchanges.Credentials("k", "s", "p")
        repository.connectIn(this, Exchanges.OKX, key, { said += it }, { said += "ended" })
        advanceUntilIdle()

        // The screen is answered as before, and a refusal of trades is not told.
        assertEquals(listOf(null, "ended", null, "ended"), said)
        for (exchange in listOf(Exchanges.BINANCE, Exchanges.OKX)) {
            val calls = gateway.calls.filter { it.endsWith(exchange) }.map { it.substringBefore(' ') }
            assertEquals(listOf(if (exchange == Exchanges.OKX) "connect" else "refresh", "trades"), calls)
        }

        gateway.left = 1
        repository.readTrades(Exchanges.BINANCE)
        assertEquals("A refusal does not keep the exchange from being read later", 5, gateway.calls.size)
    }

    @Test fun aReadingThatDoesNotMoveOnIsNotRepeated() = runTest {
        // A reading whose answer another reading has overtaken says there is no more, whatever the exchange said.
        ExchangeHistories.saw(context, snapshot(NOW - 1, "BTC" to 0.5))
        val overtaken = object : TradeSource {
            override fun trades(cursor: String, held: Set<String>): TradePage {
                pages += TradePage(listOf(trade("b")), "two", false)
                read()
                return TradePage(listOf(trade("a")), "one", true)
            }
        }

        assertFalse(ExchangeHistories.readTrades(context, Exchanges.BINANCE) { overtaken })

        assertEquals(listOf("b"), kept().trades.map { it.id })
        assertEquals("two", kept().reading.cursor)
    }

    @Test fun balancesThatWereNotReadAreNotFollowedByTrades() = runTest {
        val gateway = object : ExchangeGateway {
            var trades = 0
            override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) = Unit
            override fun refresh(context: Context, exchange: String) = throw IOException("no network")
            override fun readTrades(context: Context, exchange: String): Boolean = (++trades).let { false }
        }
        val said = mutableListOf<String?>()

        ExchangeRepository(context, gateway, StandardTestDispatcher(testScheduler))
            .refreshIn(this, Exchanges.BINANCE, { said += it }, { said += "ended" })
        advanceUntilIdle()

        assertEquals(listOf<String?>("Не удалось прочитать ответ биржи.", "ended"), said)
        assertEquals(0, gateway.trades)
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val NOW = 1_800_000_000_000L
    }
}
