package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.ExchangeTransfer
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.TransferPage
import com.coinfolio.portfolio.data.transferSourceOf
import com.coinfolio.portfolio.data.wallets.PublicMark
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the app asks Binance and OKX for their deposits and withdrawals and what it makes of the answers: which
 * requests, how far back and from where on (the cursor), and each field of a transfer read from an answer shaped as
 * the exchange's documentation shows it. The answers come from a fake [Exchanges.Http], so nothing leaves the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeTransfersTest {
    private val real = Exchanges.http

    /** Each request sent for transfers: "in" or "out" and its query as asked, without the signature. */
    private val asked = mutableListOf<String>()

    /** The rows answered to a request for deposits ("in") or withdrawals ("out"), from its query. */
    private var rows: (String, Map<String, String>) -> List<String> = { _, _ -> emptyList() }

    private val binance = transferSourceOf(Exchanges.BINANCE, Exchanges.Credentials("key-1", "secret-1"))!!
    private val okx = transferSourceOf(Exchanges.OKX, Exchanges.Credentials("key-2", "secret-2", "pass-2"))!!

    @Before fun fake() {
        AppLanguage.use(false)
        Exchanges.http = Exchanges.Http { url, method, _, _ ->
            assertEquals("GET", method)
            val uri = URI(url)
            val query = uri.rawQuery.orEmpty()
            val answer = when (uri.path) {
                "/api/v3/time" -> """{"serverTime":1700000000000}"""
                "/sapi/v1/capital/deposit/hisrec" -> told("in", query)
                "/sapi/v1/capital/withdraw/history" -> told("out", query)
                "/api/v5/asset/deposit-history" -> """{"code":"0","msg":"","data":${told("in", query)}}"""
                "/api/v5/asset/withdrawal-history" -> """{"code":"0","msg":"","data":${told("out", query)}}"""
                else -> throw AssertionError("nothing answers ${uri.path}")
            }
            Exchanges.Reply(200, answer)
        }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun told(side: String, query: String): String {
        asked += "$side " + query.substringBefore("&recvWindow")
        return JSONArray(rows(side, parts(query)).map(::JSONObject)).toString()
    }

    /** The names and values of a [query]. */
    private fun parts(query: String) = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun said(t: ExchangeTransfer) = with(t) {
        "$id $time ${if (incoming) "in" else "out"} $quantity $asset fee ${fee?.quantity} ${fee?.asset}"
    }

    private fun cursor(page: TransferPage) = JSONObject(page.cursor)

    /** Reads on until the reading has caught up; the pages. */
    private fun through(read: (String) -> TransferPage, from: String = ""): List<TransferPage> {
        val pages = mutableListOf(read(from))
        while (pages.last().more) pages += read(pages.last().cursor)
        return pages
    }

    /** A deposit and a withdrawal as Binance's documentation shows them. */
    private fun binanceIn(id: String, status: Int = 1, source: String = "0x1111111111111111111111111111111111111111") =
        """{"id":"$id","amount":"0.00999800","coin":"PAXG","network":"ETH","status":$status,
        "address":"0x788cabe9236ce061e5a892e1a59395a81fc8d62c","addressTag":"","sourceAddress":"$source",
        "txId":"0xaad4654a3234aa6118af9b4b335f5ae81c360b2394721c019b5d1e75328b09f3","insertTime":1599621997000,
        "completeTime":1599623000000,"transferType":0,"confirmTimes":"12/12"}"""

    private fun binanceOut(id: String, status: Int = 6) =
        """{"id":"$id","amount":"8.91000000","transactionFee":"0.004","coin":"USDT","status":$status,
        "address":"0x94df8b352de7f46f64b01d3666bf6e936e44ce60","applyTime":"2019-10-12 11:12:02","network":"ETH",
        "txId":"0xb5ef8c13b968a406cc62a93a8bd80f9e9a906ef1b3fcf20a2e48573c17659268","transferType":0,
        "completeTime":"2019-10-12 11:22:02"}"""

    @Test fun binancesDepositAndWithdrawal() {
        rows = { side, _ -> listOf(if (side == "in") binanceIn("769800519366885376") else binanceOut("b6ae22b3")) }

        val page = binance.transfers("""{"to":$NOW}""", NOW)

        assertEquals(
            listOf(
                "in:769800519366885376 1599621997000 in 0.009998 PAXG fee null null",
                "out:b6ae22b3 1570878722000 out 8.91 USDT fee 0.004 USDT",
            ),
            page.transfers.map(::said),
        )
        val (deposit, withdrawal) = page.transfers.map { it.mark }
        assertEquals(PublicMark.ofAddress("0x1111111111111111111111111111111111111111"), deposit.address)
        assertEquals(PublicMark.ofAddress("0x94DF8b352de7f46F64b01d3666bf6e936e44ce60"), withdrawal.address)
        assertEquals(
            PublicMark.ofTransaction("0xaad4654a3234aa6118af9b4b335f5ae81c360b2394721c019b5d1e75328b09f3"),
            deposit.tx,
        )
        assertFalse(page.more)
        assertFalse(page.underWay)
    }

    @Test fun whatIsNotOverIsNotTold() {
        val deposits = listOf(0, 1, 2, 6, 7, 8).map { binanceIn("d$it", it) }
        val withdrawals = listOf(0, 1, 2, 3, 4, 5, 6).map { binanceOut("w$it", it) }
        rows = { side, _ -> if (side == "in") deposits else withdrawals }

        val page = binance.transfers("""{"to":$NOW}""", NOW)

        assertEquals("In the account, though it may be locked still", listOf("in:d1", "in:d6", "out:w6"),
            page.transfers.map { it.id })
        assertTrue("The exchange is asked again soon", page.underWay)
        for (alone in listOf("in" to binanceIn("a", 0), "in" to binanceIn("a", 8), "out" to binanceOut("a", 0),
            "out" to binanceOut("a", 2), "out" to binanceOut("a", 4))) {
            rows = { side, _ -> if (side == alone.first) listOf(alone.second) else emptyList() }
            assertTrue(alone.toString(), binance.transfers("""{"to":$NOW}""", NOW).underWay)
        }
        for (alone in listOf("in" to binanceIn("a", 2), "in" to binanceIn("a", 7), "out" to binanceOut("a", 3))) {
            rows = { side, _ -> if (side == alone.first) listOf(alone.second) else emptyList() }
            assertFalse(alone.toString(), binance.transfers("""{"to":$NOW}""", NOW).underWay)
        }
    }

    @Test fun binanceIsReadBackToItsOpeningWindowByWindow() {
        val pages = through({ binance.transfers(it, NOW) })

        val windows = asked.filter { it.startsWith("in ") }.map {
            val query = parts(it.removePrefix("in "))
            assertEquals("1000", query["limit"])
            assertEquals("true", query["includeSource"])
            query.getValue("startTime").toLong() to query.getValue("endTime").toLong()
        }
        assertEquals("One request of each kind in a reading", pages.size * 2, asked.size)
        assertEquals(
            "The withdrawals of the same days",
            windows.map { "out startTime=${it.first}&endTime=${it.second}" },
            asked.filter { it.startsWith("out ") }.map { it.removeSuffix("&limit=1000") },
        )
        assertEquals(NOW, windows.first().second)
        assertEquals("Back to July 2017", 1_498_867_200_000L, windows.last().first)
        windows.zipWithNext { newer, older -> assertEquals("No day between is missed", newer.first, older.second) }
        assertTrue("Binance takes less than ninety days", windows.all { it.second - it.first < 90 * DAY })
        assertEquals("""{"to":$NOW}""", pages.last().cursor)
    }

    @Test fun binanceIsThenAskedForWhatIsNewAndTheWeekBefore() {
        val later = NOW + 30 * DAY

        val page = binance.transfers("""{"to":$NOW}""", later)

        assertEquals("startTime=${NOW - 7 * DAY}&endTime=$later&limit=1000", asked[1].removePrefix("out "))
        assertFalse(page.more)
        assertEquals("""{"to":$later}""", page.cursor)

        asked.clear()
        val far = NOW + 100 * DAY
        val pages = through({ binance.transfers(it, far) }, page.cursor.replace("$later", "$NOW"))
        assertEquals("More than ninety days are read in two", 2, pages.size)
        assertEquals("From where the last whole reading ended, not from its own middle", """{"to":$far}""",
            pages.last().cursor)
    }

    @Test fun aReadingStoppedHalfWayGoesOnFromThere() {
        val first = binance.transfers("", NOW)
        asked.clear()

        // The next one is made a day later: it goes on back, and what came since is left to the reading after it.
        val second = binance.transfers(first.cursor, NOW + DAY)

        assertTrue(asked[0], asked[0].contains("endTime=${NOW - 89 * DAY}&"))
        assertEquals("As new as the reading's beginning", NOW, cursor(second).getLong("top"))
    }

    /** A deposit and a withdrawal as OKX's documentation shows them. */
    private fun okxIn(id: String, ts: Long, state: String = "2", tx: String = "0xaa$id", from: String = "") =
        """{"actualDepBlkConfirm":"2","amt":"1.5","ccy":"USDT","chain":"USDT-TRC20","depId":"$id","from":"",
        "fromWdId":"$from","state":"$state","to":"TN4hGjVXMzy","ts":"$ts","txId":"$tx"}"""

    private fun okxOut(id: String, ts: Long, state: String = "2", tx: String = "0x35$id") =
        """{"chain":"ETH-Ethereum","fee":"0.007","feeCcy":"ETH","ccy":"USDT","amt":"0.029809","txId":"$tx",
        "from":"156****359","to":"0xa30d1fab7CF18C7B6C579a30d1fab7CF18C7B6C5","state":"$state","ts":"$ts",
        "wdId":"$id"}"""

    @Test fun okxsDepositAndWithdrawal() {
        val deposited = okxIn("88", 1_655_251_100_000)
        val withdrawn = okxOut("154", 1_655_251_200_000)
        rows = { side, _ -> listOf(if (side == "in") deposited else withdrawn) }

        val page = okx.transfers("", NOW)

        assertEquals(
            listOf(
                "in:88 1655251100000 in 1.5 USDT fee null null",
                "out:154 1655251200000 out 0.029809 USDT fee 0.007 ETH",
            ),
            page.transfers.map(::said),
        )
        val (deposit, withdrawal) = page.transfers.map { it.mark }
        assertNull("OKX does not say where a deposit came from", deposit.address)
        assertEquals(PublicMark.ofTransaction("0xaa88"), deposit.tx)
        assertEquals(PublicMark.ofAddress("0xa30d1fab7cf18c7b6c579a30d1fab7cf18c7b6c5"), withdrawal.address)
        assertEquals(PublicMark.ofTransaction("0x35154"), withdrawal.tx)
        assertFalse("Fewer than a hundred: there is no more", page.more)
        assertEquals("""{"to":$NOW}""", page.cursor)
        assertEquals(listOf("in after=$NOW&limit=100", "out after=$NOW&limit=100"), asked)
    }

    @Test fun aTransferWithinOkxIsToldByItsWithdrawalsNumber() {
        val deposited = okxIn("88", 5, tx = "", from = "154")
        val withdrawn = okxOut("154", 5, tx = "")
        rows = { side, _ -> listOf(if (side == "in") deposited else withdrawn) }

        val (deposit, withdrawal) = okx.transfers("", NOW).transfers.map { it.mark.tx }

        assertEquals(PublicMark.ofTransaction("154"), deposit)
        assertEquals(deposit, withdrawal)
    }

    @Test fun okxsTransfersThatAreNotOver() {
        for ((side, state, underWay) in listOf(
            Triple("in", "0", true), Triple("in", "1", true), Triple("in", "8", false), Triple("in", "11", false),
            Triple("out", "0", true), Triple("out", "1", true), Triple("out", "7", true), Triple("out", "-3", true),
            Triple("out", "-1", false), Triple("out", "-2", false),
        )) {
            val row = if (side == "in") okxIn("1", 5, state) else okxOut("1", 5, state)
            rows = { asked, _ -> if (asked == side) listOf(row) else emptyList() }
            val page = okx.transfers("", NOW)
            assertEquals("$side $state", 0, page.transfers.size)
            assertEquals("$side $state", underWay, page.underWay)
        }
    }

    @Test fun okxIsReadBackAPageOfEachAtOnce() {
        // 250 deposits, one a minute, the last a minute ago; two withdrawals.
        val times = (1..250L).map { NOW - it * 60_000 }
        rows = { side, query ->
            val before = query.getValue("after").toLong()
            if (side == "in") times.filter { it < before }.take(100).map { okxIn("$it", it) }
            else listOf(NOW - 1, NOW - 2).filter { it < before }.map { okxOut("$it", it) }
        }

        val pages = through({ okx.transfers(it, NOW) })

        assertEquals(3, pages.size)
        assertEquals("The withdrawals are at their end after the first", 4, asked.size)
        val read = pages.flatMap { it.transfers }.filter { it.incoming }.map { it.time }
        assertEquals("Each deposit", times, read.distinct())
        assertEquals("The last of a page is asked about again, for others of its moment", 252, read.size)
        assertEquals("""{"to":$NOW}""", pages.last().cursor)

        val week = NOW + 7 * DAY
        val before = """{"to":${week - 101 * 60_000}}"""
        assertTrue("The page ends before what was read then", okx.transfers(before, week).more)
        assertFalse("What was read before, but for a week, is not read again",
            okx.transfers("""{"to":${week - 99 * 60_000}}""", week).more)
    }

    @Test fun aCursorThatCannotBeReadStartsOver() {
        assertTrue(binance.transfers("nonsense", NOW).more)
        assertEquals("""{"to":$NOW}""", okx.transfers("nonsense", NOW).cursor)
    }

    @Test fun rowsThatSayNothingAreLeftOut() {
        rows = { side, _ ->
            if (side == "in") listOf(
                binanceIn("a").replace("0.00999800", "0"),
                binanceIn("b").replace("1599621997000", "0").replace("1599623000000", "0"),
                binanceIn("c").replace("\"insertTime\":1599621997000,", ""),
            ) else listOf(
                binanceOut("a").replace("8.91000000", "x"),
                binanceOut("b").replace("2019-10-12 11:12:02", "yesterday"),
                binanceOut("c").replace("0.004", "0"),
            )
        }

        assertEquals(
            listOf(
                "in:c 1599623000000 in 0.009998 PAXG fee null null",
                "out:c 1570878722000 out 8.91 USDT fee null null",
            ),
            binance.transfers("""{"to":$NOW}""", NOW).transfers.map(::said),
        )
        rows = { side, _ ->
            if (side == "in") listOf(okxIn("a", 0), okxIn("b", 5).replace("1.5", "")) else
                listOf(okxOut("a", 5).replace("\"feeCcy\":\"ETH\",", ""))
        }
        assertEquals("A fee whose coin is not told is in the coin sent",
            listOf("out:a 5 out 0.029809 USDT fee 0.007 USDT"), okx.transfers("", NOW).transfers.map(::said))
    }

    @Test fun otherExchangesTransfersAreNotRead() {
        for (exchange in Exchanges.ALL.filter { it != Exchanges.BINANCE && it != Exchanges.OKX }) {
            assertNull(exchange, transferSourceOf(exchange, Exchanges.Credentials("k", "s", "p")))
        }
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
        const val NOW = 1_800_000_000_000L
    }
}
