package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.ExchangeTrade
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.TradePage
import com.coinfolio.portfolio.data.tradeSourceOf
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
 * What the app asks Binance and OKX for their spot trades and what it makes of the answers: which requests, in what
 * order and from where on (the cursor), how a long history is read a few requests at a time, and each field of a
 * trade read from an answer shaped as the exchange's documentation shows it. The answers come from a fake
 * [Exchanges.Http], so nothing leaves the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeTradesTest {
    private val real = Exchanges.http

    /** Each request sent: its path with its query, as asked. */
    private val asked = mutableListOf<String>()
    private val headers = mutableListOf<Map<String, String>>()

    /** Answers a request for trades from its query; public requests are answered by path. */
    private var trades: (Map<String, String>) -> String = { "[]" }
    private var symbols = listOf<String>()

    private val binance = tradeSourceOf(Exchanges.BINANCE, Exchanges.Credentials("key-1", "secret-1"))!!
    private val okx = tradeSourceOf(Exchanges.OKX, Exchanges.Credentials("key-2", "secret-2", "pass-2"))!!

    @Before fun fake() {
        AppLanguage.use(false)
        Exchanges.http = Exchanges.Http { url, method, sent, _ ->
            assertEquals("GET", method)
            val uri = URI(url)
            asked += uri.path + (uri.rawQuery?.let { "?$it" } ?: "")
            headers += sent
            val prices = symbols.map { JSONObject().put("symbol", it).put("price", "1") }
            Exchanges.Reply(
                200,
                when (uri.path) {
                    "/api/v3/time" -> """{"serverTime":1700000000000}"""
                    "/api/v3/ticker/price" -> JSONArray(prices).toString()
                    "/api/v3/myTrades", "/api/v5/trade/fills-history" -> trades(parts(uri.rawQuery ?: ""))
                    else -> throw AssertionError("nothing answers ${uri.path}")
                },
            )
        }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    /** The names and values of a [query]. */
    private fun parts(query: String) = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    /** The requests for Binance's trades: "pair from number". */
    private fun binanceAsked() = asked.filter { it.startsWith("/api/v3/myTrades") }.map {
        val query = parts(it.substringAfter('?'))
        assertEquals("1000", query["limit"])
        "${query["symbol"]} from ${query["fromId"]}"
    }

    /** A Binance trade as its documentation shows one, numbered [id]. */
    private fun binanceRow(id: Long, buyer: Boolean = true) = """{"symbol":"BNBBTC","id":$id,"orderId":100234,
        "orderListId":-1,"price":"4.00000100","qty":"12.00000000","quoteQty":"48.000012","commission":"10.10000000",
        "commissionAsset":"BNB","time":1499865549590,"isBuyer":$buyer,"isMaker":false,"isBestMatch":true}"""

    private fun said(trade: ExchangeTrade) = with(trade) {
        val side = if (filled.buy) "buy" else "sell"
        "$id $time $side ${filled.quantity} $base at ${filled.price} $quote fee ${fee?.quantity} ${fee?.asset}"
    }

    private fun cursor(page: TradePage) = JSONObject(page.cursor)

    @Test fun binanceReadsEachPairOfWhatIsHeldFromItsFirstTrade() {
        symbols = listOf("BTCUSDT", "BTCEUR", "DOGEUSDT", "ETHBTC", "USDCUSDT", "XRPUSDT")
        val two = "[${binanceRow(28457)}, ${binanceRow(28460, buyer = false)}]"
        trades = { if (it["symbol"] == "BTCUSDT") two else "[]" }

        val page = binance.trades("", setOf("BTC", "DOGE", "USDT", "USDC"))

        assertEquals(
            "The pairs there are, the clock, then each pair of a coin held (dollars are not looked for as bought)",
            listOf("/api/v3/ticker/price", "/api/v3/time"),
            asked.take(2),
        )
        assertEquals(listOf("BTCEUR from 0", "BTCUSDT from 0", "DOGEUSDT from 0"), binanceAsked())
        assertEquals(
            listOf(
                "BTCUSDT:28457 1499865549590 buy 12.0 BTC at 4.000001 USDT fee 10.1 BNB",
                "BTCUSDT:28460 1499865549590 sell 12.0 BTC at 4.000001 USDT fee 10.1 BNB",
            ),
            page.trades.map(::said),
        )
        assertFalse("The round is through", page.more)
        assertEquals("""{"BTC-USDT":28461}""", cursor(page).getJSONObject("next").toString())
        assertEquals(0, cursor(page).getJSONArray("left").length())
    }

    @Test fun binanceRequestsForTradesAreSignedWithTheKey() {
        symbols = listOf("BTCUSDT")

        binance.trades("", setOf("BTC"))

        val request = asked.single { it.startsWith("/api/v3/myTrades") }
        val query = request.substringAfter('?')
        assertTrue(query, query.startsWith("symbol=BTCUSDT&fromId=0&limit=1000&recvWindow=10000&timestamp="))
        assertEquals(
            Exchanges.binanceSignature(query.substringBefore("&signature="), "secret-1"),
            query.substringAfter("&signature="),
        )
        assertEquals(mapOf("X-MBX-APIKEY" to "key-1"), headers[asked.indexOf(request)])
    }

    @Test fun binanceGoesOnFromTheTradeAfterTheLastRead() {
        symbols = listOf("BTCUSDT", "DOGEUSDT")
        val two = "[${binanceRow(7)}, ${binanceRow(9)}]"
        trades = { if (it["symbol"] == "BTCUSDT" && it["fromId"] == "0") two else "[]" }
        val first = binance.trades("", setOf("BTC", "DOGE"))
        asked.clear()

        val second = binance.trades(first.cursor, setOf("BTC", "DOGE"))

        assertEquals("The pairs there are now are asked for again", "/api/v3/ticker/price", asked.first())
        assertEquals(listOf("BTCUSDT from 10", "DOGEUSDT from 0"), binanceAsked())
        assertEquals(emptyList<String>(), second.trades.map(::said))
        assertEquals("Nothing new: the place is kept", first.cursor, second.cursor)
    }

    @Test fun aFullAnswerOfBinanceTradesIsFollowedByTheNext() {
        symbols = listOf("BTCUSDT")
        trades = {
            when (it["fromId"]) {
                "0" -> (0L until FULL).joinToString(",", "[", "]") { id -> binanceRow(id) }
                "$FULL" -> "[${binanceRow(FULL)}, ${binanceRow(FULL + 4)}]"
                else -> throw AssertionError("asked from ${it["fromId"]}")
            }
        }

        val page = binance.trades("", setOf("BTC"))

        assertEquals(listOf("BTCUSDT from 0", "BTCUSDT from $FULL"), binanceAsked())
        assertEquals(FULL.toInt() + 2, page.trades.size)
        assertEquals(FULL + 5, cursor(page).getJSONObject("next").getLong("BTC-USDT"))
        assertFalse(page.more)
    }

    /** An exchange that answers wrongly must not be asked without end. */
    @Test fun aFullAnswerThatDoesNotMoveOnIsNotAskedForAgain() {
        symbols = listOf("BTCUSDT")
        trades = { (0L until FULL).joinToString(",", "[", "]") { id -> binanceRow(id) } }

        val page = binance.trades("", setOf("BTC"))

        assertEquals(listOf("BTCUSDT from 0", "BTCUSDT from $FULL"), binanceAsked())
        assertFalse(page.more)
    }

    @Test fun binanceReadsAFewPairsATimeAndSaysThereIsMore() {
        val coins = listOf("ADA", "BTC", "DOGE", "ETH", "LINK", "SOL", "TON")
        symbols = coins.map { "${it}USDT" }
        trades = { "[${binanceRow(3)}]" }

        val first = binance.trades("", coins.toSet())

        assertEquals(coins.take(BATCH).map { "${it}USDT from 0" }, binanceAsked())
        assertTrue("Two pairs are left for the next reading", first.more)
        assertEquals("""["SOL-USDT","TON-USDT"]""", cursor(first).getJSONArray("left").toString())
        assertEquals(BATCH, first.trades.size)
        asked.clear()

        val second = binance.trades(first.cursor, coins.toSet())

        assertEquals("The round goes on where it stopped, the pairs not asked for again", 2, asked.size)
        assertEquals(listOf("SOLUSDT from 0", "TONUSDT from 0"), binanceAsked())
        assertFalse(second.more)
        assertEquals(coins.size, cursor(second).getJSONObject("next").length())
    }

    @Test fun aPairTradedBeforeIsReadThoughItsCoinIsHeldNoLonger() {
        symbols = listOf("BTCUSDT", "XRPUSDT")

        binance.trades("""{"next":{"XRP-USDT":5,"LUNA-BUSD":8},"left":[]}""", setOf("BTC"))

        assertEquals("A pair Binance has no longer is not asked for", listOf("BTCUSDT from 0", "XRPUSDT from 5"),
            binanceAsked())
    }

    @Test fun binanceRowsThatAreNotTradesAreLeftOut() {
        symbols = listOf("BTCUSDT")
        trades = {
            """[{"id":1,"price":"0","qty":"1","time":5,"isBuyer":true},
                {"id":2,"price":"10","qty":"NaN","time":5,"isBuyer":true},
                {"id":3,"price":"10","qty":"1","isBuyer":true},
                {"price":"10","qty":"1","time":5,"isBuyer":true},
                {"id":4,"price":"10","qty":"2","time":5,"isBuyer":true,"commission":"0","commissionAsset":"BNB"}]"""
        }

        val page = binance.trades("", setOf("BTC"))

        assertEquals(listOf("BTCUSDT:4 5 buy 2.0 BTC at 10.0 USDT fee null null"), page.trades.map(::said))
        val next = cursor(page).getJSONObject("next").getLong("BTC-USDT")
        assertEquals("The numbers seen are passed all the same", 5, next)
    }

    @Test fun aCursorThatCannotBeReadStartsOver() {
        symbols = listOf("BTCUSDT")

        binance.trades("not a cursor", setOf("BTC"))

        assertEquals(listOf("BTCUSDT from 0"), binanceAsked())
    }

    /** The requests for OKX's fills, without what is the same in each. */
    private fun okxAsked() = asked.map {
        assertTrue(it, it.startsWith(OKX_FILLS))
        it.removePrefix(OKX_FILLS)
    }

    /** An OKX fill as its documentation shows one, with the bill number [bill]. */
    private fun okxRow(bill: Long, side: String = "buy", fee: String = "-0.00000192834") = """{"side":"$side",
        "fillSz":"0.00192834","fillPx":"51858","fee":"$fee","ordId":"680800019749904384","feeRate":"-0.001",
        "instType":"SPOT","instId":"BTC-USDT","billId":"$bill","subType":"1","fillTime":"1708587373361",
        "execType":"T","tradeId":"744876980","feeCcy":"BTC","ts":"1708587373362","tradeQuoteCcy":"USDT"}"""

    private fun okxAnswer(bills: Iterable<Long>) =
        bills.joinToString(",", """{"code":"0","msg":"","data":[""", "]}") { okxRow(it) }

    @Test fun okxReadsItsNewestFillsAndRemembersTheNewest() {
        trades = { """{"code":"0","msg":"","data":[${okxRow(TOP)}, ${okxRow(TOP - 4, "sell", "0.5")}]}""" }

        val page = okx.trades("", emptySet())

        assertEquals(listOf(""), okxAsked())
        assertEquals(
            listOf(
                "$TOP 1708587373361 buy 0.00192834 BTC at 51858.0 USDT fee 1.92834E-6 BTC",
                // A rebate is not a fee taken.
                "${TOP - 4} 1708587373361 sell 0.00192834 BTC at 51858.0 USDT fee null null",
            ),
            page.trades.map(::said),
        )
        assertFalse(page.more)
        assertEquals("""{"last":"$TOP"}""", page.cursor)
    }

    @Test fun okxRequestsForFillsAreSignedWithTheKeyAndPassphrase() {
        trades = { okxAnswer(emptyList()) }

        okx.trades("", emptySet())

        val sent = headers.single()
        assertEquals("key-2", sent["OK-ACCESS-KEY"])
        assertEquals("pass-2", sent["OK-ACCESS-PASSPHRASE"])
        val stamp = sent.getValue("OK-ACCESS-TIMESTAMP")
        assertEquals(Exchanges.okxSignature(stamp, "GET", asked.single(), "", "secret-2"), sent["OK-ACCESS-SIGN"])
    }

    @Test fun aFullAnswerOfOkxFillsIsFollowedByOlderOnes() {
        trades = {
            when (it["after"]) {
                null -> okxAnswer(TOP downTo TOP - 99)
                "${TOP - 99}" -> okxAnswer(TOP - 100 downTo TOP - 104)
                else -> throw AssertionError("asked after ${it["after"]}")
            }
        }

        val page = okx.trades("", emptySet())

        assertEquals(listOf("", "&after=${TOP - 99}"), okxAsked())
        assertEquals(105, page.trades.size)
        assertFalse(page.more)
        assertEquals("""{"last":"$TOP"}""", page.cursor)
    }

    /** An exchange that answers wrongly must not be asked without end. */
    @Test fun anOkxAnswerThatGoesNoFurtherBackEndsTheReading() {
        trades = { okxAnswer(TOP downTo TOP - 99) }

        val page = okx.trades("", emptySet())

        assertEquals(listOf("", "&after=${TOP - 99}"), okxAsked())
        assertFalse(page.more)
        assertEquals("""{"last":"$TOP"}""", page.cursor)
    }

    @Test fun okxStopsAtTheFillItReadBefore() {
        trades = { okxAnswer(TOP downTo TOP - 99) }

        val page = okx.trades("""{"last":"${TOP - 40}"}""", emptySet())

        assertEquals("One request: the answer reaches what was read", listOf(""), okxAsked())
        assertEquals("Only the fills after it", (TOP downTo TOP - 39).map { "$it" }, page.trades.map { it.id })
        assertFalse(page.more)
        assertEquals("""{"last":"$TOP"}""", page.cursor)
    }

    @Test fun aLongOkxHistoryIsReadInSeveralReadings() {
        // Three hundred and twenty fills: three full answers in the first reading, the rest in the second.
        trades = {
            val from = it["after"]?.toLong()?.minus(1) ?: TOP
            okxAnswer(from downTo maxOf(from - 99, TOP - 319))
        }

        val first = okx.trades("""{"last":"5"}""", emptySet())

        assertEquals(listOf("", "&after=${TOP - 99}", "&after=${TOP - 199}"), okxAsked())
        assertTrue(first.more)
        assertEquals(300, first.trades.size)
        assertEquals("""{"last":"5","after":"${TOP - 299}","top":"$TOP"}""", first.cursor)
        asked.clear()

        val second = okx.trades(first.cursor, emptySet())

        assertEquals(listOf("&after=${TOP - 299}"), okxAsked())
        assertEquals(20, second.trades.size)
        assertFalse(second.more)
        assertEquals("The newest of the reading that began it", """{"last":"$TOP"}""", second.cursor)
    }

    @Test fun okxWithNoFillsKeepsWhatItKnew() {
        trades = { okxAnswer(emptyList()) }

        assertEquals("{}", okx.trades("", emptySet()).cursor)
        assertEquals("""{"last":"77"}""", okx.trades("""{"last":"77"}""", emptySet()).cursor)
    }

    @Test fun okxRowsThatAreNotSpotFillsAreLeftOut() {
        trades = {
            """{"code":"0","data":[
                {"billId":"9","instId":"BTC-USDT-SWAP","side":"buy","fillSz":"1","fillPx":"2","fillTime":"5"},
                {"billId":"8","instId":"BTC-USDT","side":"","fillSz":"1","fillPx":"2","fillTime":"5"},
                {"billId":"7","instId":"BTC-USDT","side":"buy","fillSz":"0","fillPx":"2","fillTime":"5"},
                {"billId":"6","instId":"BTC-USDT","side":"buy","fillSz":"1","fillPx":"2"},
                {"instId":"BTC-USDT","side":"buy","fillSz":"1","fillPx":"2","fillTime":"5"},
                {"billId":"4","instId":"ETH-BTC","side":"sell","fillSz":"1","fillPx":"2","ts":"5","fee":"-0.1",
                 "feeCcy":"BTC"}]}"""
        }

        val page = okx.trades("", emptySet())

        assertEquals(listOf("4 5 sell 1.0 ETH at 2.0 BTC fee 0.1 BTC"), page.trades.map(::said))
        assertEquals("""{"last":"9"}""", page.cursor)
    }

    @Test fun anExchangesRefusalIsSaidAndNothingIsRead() {
        Exchanges.http = Exchanges.Http { _, _, _, _ -> Exchanges.Reply(429, "{}") }

        val refused = runCatching { okx.trades("", emptySet()) }.exceptionOrNull()

        assertTrue(refused is Exchanges.ExchangeException)
        assertEquals("OKX ограничила частоту запросов. Повторите через минуту.", refused!!.message)
    }

    @Test fun otherExchangesTradesAreNotReadYet() {
        val key = Exchanges.Credentials("key", "secret")
        assertNull(tradeSourceOf(Exchanges.BYBIT, key))
        assertNull(tradeSourceOf(Exchanges.COINBASE, key))
        assertNull(tradeSourceOf(Exchanges.KRAKEN, key))
    }

    private companion object {
        /** As many trades as Binance gives at once, and as many requests as one reading makes. */
        const val FULL = 1000L
        const val BATCH = 5
        const val OKX_FILLS = "/api/v5/trade/fills-history?instType=SPOT&limit=100"
        const val TOP = 680_800_019_754_098_688L
    }
}
