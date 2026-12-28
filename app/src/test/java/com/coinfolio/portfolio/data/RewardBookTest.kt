package com.coinfolio.portfolio.data

import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the app reads of the rewards of each exchange's earn products, and how long it is kept. The answers have the
 * form of the examples in the exchanges' documentation; one the test has none for is an error.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RewardBookTest {
    private val real = Exchanges.http
    private val sent = mutableListOf<String>()
    private var now = NOW

    /** What a path answers to its query. */
    private val answers = HashMap<String, (Map<String, String>) -> String?>()
    private val book = RewardBook(
        { Exchanges.client(it, Exchanges.Credentials("key", "c2VjcmV0", "pass")).rewards() }, Dispatchers.Unconfined,
    ) { now }

    @Before fun fake() {
        Exchanges.http = Exchanges.Http { url, method, _, _ ->
            val uri = URI(url)
            val query = uri.rawQuery.orEmpty().split('&').filter { '=' in it }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            val told = answers[uri.path]?.invoke(query)
            sent += "$method ${uri.path}"
            Exchanges.Reply(if (told == null) 400 else 200, told ?: "{}")
        }
        answers["/api/v3/time"] = { """{"serverTime":1700000000000}""" }
        answers["/v5/market/time"] = { """{"retCode":0,"time":1700000000000}""" }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun read(exchange: String): RewardReading = runBlocking {
        book.read(listOf(exchange))
        book.state.value.getValue(exchange)
    }

    /** The rewards by how many hours ago they came. */
    private fun RewardReading.told() = paid.map { "${(NOW - it.at) / HOUR}h ${it.amount} ${it.asset}" }

    private fun binance(path: String, vararg rows: String) {
        answers["/sapi/v1/$path"] = { """{"rows":[${rows.joinToString(",")}],"total":${rows.size}}""" }
    }

    @Test fun binanceTellsOfEachProduct() {
        val flexible = """"projectId":"USDT001","type":"BONUS""""
        binance(
            "simple-earn/flexible/history/rewardsRecord",
            """{"asset":"USDT","rewards":"0.5",$flexible,"time":${NOW - HOUR}}""",
            """{"asset":"USDT","rewards":"0",$flexible,"time":${NOW - HOUR}}""",
            """{"asset":"USDT","rewards":"0.25",$flexible,"time":${NOW - 40 * DAY}}""",
        )
        binance(
            "simple-earn/locked/history/rewardsRecord",
            """{"positionId":1,"time":${NOW - 3 * HOUR},"asset":"BNB","lockPeriod":"30","amount":"0.01"}""",
        )
        binance("onchain-yields/locked/history/rewardsRecord")
        binance(
            "soft-staking/history/rewardsRecord",
            """{"asset":"ADA","rewards":"0.002","rewardAsset":"BNB","avgAmount":"2","time":${NOW - 2 * HOUR}}""",
        )
        binance(
            "eth-staking/eth/history/wbethRewardsHistory",
            """{"time":${NOW - 5 * HOUR},"amountInETH":"0.0003","holding":"1","holdingInETH":"1.05"}""",
        )
        val reading = read(Exchanges.BINANCE)
        assertEquals(listOf("1h 0.5 USDT", "2h 0.002 BNB", "3h 0.01 BNB", "5h 3.0E-4 ETH"), reading.told())
        assertEquals("The one without an answer", listOf("sol"), reading.silent)
        assertEquals(NOW - 30 * DAY, reading.from)
        assertTrue("Reads alone: $sent", sent.all { it.startsWith("GET ") })
        assertEquals(1 + 6, sent.size)
    }

    /** More rows than are asked for: the days before the last of them are not whole, and are left out. */
    @Test fun whatIsTooMuchIsCutWhereItIsWhole() {
        for (path in listOf("simple-earn/locked", "onchain-yields/locked", "soft-staking")) {
            binance("$path/history/rewardsRecord")
        }
        binance("sol-staking/sol/history/bnsolRewardsHistory")
        binance(
            "eth-staking/eth/history/wbethRewardsHistory",
            """{"time":${NOW - 10 * HOUR},"amountInETH":"1"}""", """{"time":${NOW - 20 * DAY},"amountInETH":"2"}""",
        )
        // A reward each ten minutes, a hundred on a page.
        answers["/sapi/v1/simple-earn/flexible/history/rewardsRecord"] = { query ->
            val first = (query.getValue("current").toInt() - 1) * 100
            val rows = (first until first + 100).joinToString(",") {
                """{"asset":"USDT","rewards":"1","time":${NOW - it * HOUR / 6}}"""
            }
            """{"rows":[$rows],"total":4320}"""
        }
        val reading = read(Exchanges.BINANCE)
        assertEquals(NOW - 1999 * HOUR / 6, reading.from)
        assertEquals(2000, reading.paid.count { it.asset == "USDT" })
        assertEquals(listOf(1.0), reading.paid.filter { it.asset == "ETH" }.map { it.amount })
        assertEquals(emptyList<String>(), reading.silent)
    }

    /** OKX gives a hundred at most, earlier than a moment: two coins lent in one hour may be on two pages. */
    @Test fun okxIsReadBackToTheFirstDay() {
        val rows = (0 until 26 * 24).flatMap { hour ->
            listOf("BTC", "ETH", "USDT").map { NOW - 1 - hour * HOUR to it }
        }
        answers["/api/v5/finance/savings/lending-history"] = { query ->
            val page = rows.filter { it.first < query.getValue("after").toLong() }.take(100)
            val told = page.joinToString(",") { (at, coin) ->
                """{"ccy":"$coin","amt":"1","earnings":"0.001","rate":"0.01","ts":"$at"}"""
            }
            """{"code":"0","msg":"","data":[$told]}"""
        }
        val reading = read(Exchanges.OKX)
        assertEquals(rows.size, reading.paid.size)
        assertEquals("Each once", rows.toSet(), reading.paid.map { it.at to it.asset }.toSet())
        assertEquals(NOW - 30 * DAY, reading.from)
    }

    @Test fun bybitIsReadWeekByWeek() {
        val asked = mutableListOf<Pair<Long, Long>>()
        answers["/v5/earn/yield"] = { query ->
            val from = query.getValue("startTime").toLong()
            val to = query.getValue("endTime").toLong()
            if (query["category"] == "OnChain") {
                """{"retCode":180004,"retMsg":"not for this account"}"""
            } else {
                val more = query["cursor"]
                if (more == null) asked += from to to
                val list = if (more == null) "list" else "yield"
                val row = """"coin":"USDT","amount":"0.5","createdAt":"${to - if (more == null) HOUR else 2 * HOUR}""""
                val next = if (more == null && to == NOW) "c1" else ""
                """{"retCode":0,"result":{"$list":[{$row,"status":"Success"},{$row,"status":"Fail"}],
                    "nextPageCursor":"$next"}}"""
            }
        }
        val reading = read(Exchanges.BYBIT)
        assertEquals(listOf(1, 2, 169, 337, 505, 673).map { "${it}h 0.5 USDT" }, reading.told())
        assertEquals("Not offered is no failure", emptyList<String>(), reading.silent)
        assertEquals(listOf(7, 7, 7, 7, 2), asked.map { (from, to) -> ((to - from) / DAY).toInt() })
        assertEquals(NOW - 30 * DAY, asked.last().first)
    }

    @Test fun whatWasReadIsAskedAgainLaterOrWhenTheUserWants() {
        answers["/api/v5/finance/savings/lending-history"] = { """{"code":"0","data":[]}""" }
        val okx = listOf(Exchanges.OKX)
        assertTrue(book.stale(okx))
        read(Exchanges.OKX)
        assertFalse(book.stale(okx))
        read(Exchanges.OKX)
        assertEquals(1, sent.size)
        now += RewardBook.STALE_MILLIS + 1
        assertTrue(book.stale(okx))
        read(Exchanges.OKX)
        assertEquals(2, sent.size)
        book.again(okx)
        assertTrue(book.stale(okx))
        read(Exchanges.OKX)
        assertEquals(3, sent.size)
        book.forget(Exchanges.OKX)
        assertEquals(emptyMap<String, RewardReading>(), book.state.value)
    }

    /** The exchange is disconnected while it answers, and connected again by the key of another account. */
    @Test fun whatIsToldToAKeyThatIsGoneIsNotKept() {
        answers["/api/v5/finance/savings/lending-history"] = {
            book.forget(Exchanges.OKX)
            """{"code":"0","data":[{"ccy":"BTC","earnings":"1","ts":"${NOW - HOUR}"}]}"""
        }
        runBlocking { book.read(listOf(Exchanges.OKX)) }
        assertEquals(emptyMap<String, RewardReading>(), book.state.value)
        assertTrue(book.stale(listOf(Exchanges.OKX)))
    }

    /** Coinbase's client is not made without a key of its own kind; it has no earn products to tell of. */
    @Test fun onlySomeExchangesTell() {
        assertFalse(RewardBook.tells(Exchanges.COINBASE))
        for (exchange in Exchanges.ALL.toList() - Exchanges.COINBASE) {
            val client = Exchanges.client(exchange, Exchanges.Credentials("key", "c2VjcmV0", "pass"))
            assertEquals(exchange, RewardBook.tells(exchange), client.rewards().isNotEmpty())
        }
    }

    private companion object {
        const val NOW = 1_798_459_200_000L // 2026-12-28 12:00 UTC
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
