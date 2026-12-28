package com.coinfolio.portfolio.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * An exchange's history as it is kept in its file: what is written is what is read, to the last digit; the text of
 * version 1 is pinned, as files written by one build are read by the next; and a file that is not such a text reads
 * as nothing kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeHistoryStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val history = ExchangeHistory(
        listOf(
            ExchangeTrade("BTCUSDT:7", 1_700_000_000_123, "BTC", "USDT", TradeFill(true, 0.1 + 0.2, 61_234.56),
                TradeFee(1.0E-5, "BNB")),
            ExchangeTrade("680800019754098688", 1_700_000_500_000, "ETH", "BTC", TradeFill(false, 2.0, 0.05), null),
        ),
        TradeReading("""{"last":"9"}""", true, 1_700_000_600_000),
        listOf(
            Sighting(1_700_000_000_000, mapOf("BTC" to SeenBalance(0.5, 60_000.0), "PEPE" to SeenBalance(9.0, null))),
            Sighting(1_700_000_700_000, mapOf("PEPE" to SeenBalance(0.0, null))),
        ),
        1_700_000_800_000,
    )

    private fun said(history: ExchangeHistory) = buildString {
        for (t in history.trades) {
            append("${t.id} ${t.time} ${t.base}/${t.quote} ${t.filled.buy} ${t.filled.quantity} ${t.filled.price} ")
            appendLine("fee ${t.fee?.quantity} ${t.fee?.asset}")
        }
        with(history.reading) { appendLine("reading $cursor $more $caughtUp seen ${history.seenAt}") }
        for (s in history.sightings) {
            val changed = s.changed.entries.joinToString { "${it.key} ${it.value.quantity} ${it.value.price}" }
            appendLine("${s.at}: $changed")
        }
    }

    /** [history] of an exchange whose transfers are read too. */
    private val moved = ExchangeHistory(
        history.trades, history.reading, history.sightings, history.seenAt,
        listOf(
            ExchangeTransfer("in:88", 1_700_000_100_000, true, "BTC", 0.1 + 0.2, TransferMark(null, "aa01")),
            ExchangeTransfer("out:9", 1_700_000_200_000, false, "USDT", 25.0, TransferMark("bb02", null),
                TradeFee(1.5, "TRX")),
        ),
        TradeReading("""{"to":7}""", false, 1_700_000_300_000, underWay = true),
    )

    private fun saidOfTransfers(history: ExchangeHistory) = history.transfers.map {
        "${it.id} ${it.time} ${it.incoming} ${it.asset} ${it.quantity} ${it.mark.address} ${it.mark.tx} " +
            "fee ${it.fee?.quantity} ${it.fee?.asset}"
    } + with(history.moving) { "$cursor $more $caughtUp $underWay" }

    private fun store(name: String = "binance") = ExchangeHistoryStore(File(folder.root, "histories"), name)

    @Test fun whatIsWrittenIsRead() {
        store().write(history)

        assertEquals(said(history), said(store().read()))
        assertEquals("0.30000000000000004", store().read().trades[0].filled.quantity.toString())
    }

    @Test fun theTextOfVersionOne() {
        val text = """{"version":1,"cursor":"{\"last\":\"9\"}","more":true,"caughtUp":1700000600000,""" +
            """"seenAt":1700000800000,"trades":[""" +
            """{"id":"BTCUSDT:7","time":1700000000123,"base":"BTC","quote":"USDT","buy":true,""" +
            """"quantity":0.30000000000000004,"price":61234.56,"fee":1.0E-5,"feeAsset":"BNB"},""" +
            """{"id":"680800019754098688","time":1700000500000,"base":"ETH","quote":"BTC","buy":false,""" +
            """"quantity":2,"price":0.05}],"seen":[""" +
            """{"at":1700000000000,"held":{"BTC":{"quantity":0.5,"price":60000},"PEPE":{"quantity":9}}},""" +
            """{"at":1700000700000,"held":{"PEPE":{"quantity":0}}}]}"""

        assertEquals(text, ExchangeHistoryStore.encode(history))
        assertEquals(said(history), said(ExchangeHistoryStore.decode(text)))
    }

    @Test fun theTransfersStandBesideWhatVersionOneAlwaysHeld() {
        val text = ExchangeHistoryStore.encode(moved)

        assertEquals(
            ExchangeHistoryStore.encode(history).dropLast(1) + ""","moves":[""" +
                """{"id":"in:88","time":1700000100000,"in":true,"asset":"BTC","quantity":0.30000000000000004,""" +
                """"tx":"aa01"},""" +
                """{"id":"out:9","time":1700000200000,"in":false,"asset":"USDT","quantity":25,"address":"bb02",""" +
                """"fee":1.5,"feeAsset":"TRX"}],"moving":{"cursor":"{\"to\":7}","more":false,""" +
                """"caughtUp":1700000300000,"underWay":true}}""",
            text,
        )
        val read = ExchangeHistoryStore.decode(text)
        assertEquals(said(history), said(read))
        assertEquals(saidOfTransfers(moved), saidOfTransfers(read))
        assertEquals("A file of an app that read none", saidOfTransfers(ExchangeHistory()),
            saidOfTransfers(ExchangeHistoryStore.decode(ExchangeHistoryStore.encode(history))))
    }

    @Test fun transfersThatCannotBeReadMakeNoHistory() {
        val text = ExchangeHistoryStore.encode(moved)

        assertEquals(said(ExchangeHistory()), said(ExchangeHistoryStore.decode(text.replace("\"in\":true,", ""))))
    }

    @Test fun eachExchangeHasItsOwnFile() {
        store("binance").write(history)

        assertEquals(0, store("okx").read().trades.size)
        assertEquals(2, store("binance").read().trades.size)
    }

    @Test fun deletedIsNothingKept() {
        store().write(history)

        store().delete()

        assertEquals(said(ExchangeHistory()), said(store().read()))
        assertTrue("A history can be kept again", store().apply { write(history) }.read().trades.isNotEmpty())
    }

    @Test fun aFileThatIsNotAHistoryReadsAsNothingKept() {
        val empty = said(ExchangeHistory())
        assertEquals("No file", empty, said(store().read()))
        val whole = ExchangeHistoryStore.encode(history)
        val texts = listOf("", "not json", "[]", whole.replace("\"version\":1", "\"version\":2"),
            whole.replace("\"time\":1700000000123,", ""), whole.dropLast(9))
        assertEquals("Each of them is another text", texts.size + 1, (texts + whole).toSet().size)
        for (text in texts) {
            File(folder.root, "histories").apply { mkdirs() }.resolve("binance").writeText(text)
            assertEquals(text, empty, said(store().read()))
        }
    }
}
