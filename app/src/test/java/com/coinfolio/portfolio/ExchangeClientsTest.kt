package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.EarnKind
import com.coinfolio.portfolio.data.EarnReading
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.holdings
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Golden tests of what the app asks Binance and OKX and what it makes of their answers: the requests (paths, methods,
 * signatures, headers), the balances and prices read from canned answers, and the text said for each kind of error.
 * The answers come from a fake [Exchanges.Http], so nothing leaves the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeClientsTest {
    private val real = Exchanges.http

    /** Each request sent: the method, the URL and the headers. */
    private val sent = mutableListOf<Triple<String, String, Map<String, String>>>()

    /** The answer to each path; a path without one fails the test. */
    private val answers = HashMap<String, () -> Exchanges.Reply>()

    private val binance = Exchanges.Credentials("key-1", "secret-1")
    private val okx = Exchanges.Credentials("key-2", "secret-2", "pass-2")

    @Before fun fake() {
        AppLanguage.use(false)
        Exchanges.http = Exchanges.Http { url, method, headers, _ ->
            sent += Triple(method, url, headers)
            val path = URI(url).path
            answers[path]?.invoke() ?: throw AssertionError("nothing answers $method $path")
        }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun answer(path: String, body: String, status: Int = 200) {
        answers[path] = { Exchanges.Reply(status, body) }
    }

    private fun said(call: () -> Unit): String? = try {
        call()
        fail("nothing was refused")
        null
    } catch (e: Exchanges.ExchangeException) {
        e.message
    }

    private fun query(url: String) =
        URI(url).rawQuery.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    @Test fun binanceAsksForTheKeysRestrictionsSignedAtTheServersTime() {
        answer("/api/v3/time", """{"serverTime":1700000000000}""")
        answer("/sapi/v1/account/apiRestrictions", """{"enableReading":true,"enableWithdrawals":false}""")

        Exchanges.client(Exchanges.BINANCE, binance).verify()

        assertEquals(Triple("GET", "https://api.binance.com/api/v3/time", emptyMap<String, String>()), sent[0])
        val (method, url, headers) = sent[1]
        assertEquals("GET", method)
        assertTrue(url, url.startsWith("https://api.binance.com/sapi/v1/account/apiRestrictions?recvWindow=10000&"))
        val signed = URI(url).rawQuery.substringBefore("&signature=")
        assertEquals(Exchanges.binanceSignature(signed, "secret-1"), query(url)["signature"])
        val stamp = query(url).getValue("timestamp").toLong()
        assertTrue("the server's time, not the phone's: $stamp", Math.abs(stamp - 1_700_000_000_000L) < 60_000)
        assertEquals(mapOf("X-MBX-APIKEY" to "key-1"), headers)
        assertEquals(2, sent.size)
    }

    @Test fun aBinanceKeyThatCanTradeIsRefused() {
        answer("/api/v3/time", """{"serverTime":1700000000000}""")
        answer("/sapi/v1/account/apiRestrictions", """{"enableReading":true,"enableSpotAndMarginTrading":true}""")

        assertEquals(
            "Ключ Binance разрешает не только чтение. Создайте ключ, где включено только «Включить чтение» " +
                "(Enable Reading).",
            said { Exchanges.client(Exchanges.BINANCE, binance).verify() },
        )
    }

    /** Also by a permission the app does not know yet; what only reads by the FIX API is no reason. */
    @Test fun aBinanceKeyMayDoNothingButRead() {
        answer("/api/v3/time", """{"serverTime":1700000000000}""")
        fun key(more: String) = answer(
            "/sapi/v1/account/apiRestrictions",
            """{"ipRestrict":true,"createTime":1623840271000,"enableReading":true,$more}""",
        )
        key(""""enableFixReadOnly":true,"enableMargin":false,"permitsUniversalTransfer":false""")
        Exchanges.client(Exchanges.BINANCE, binance).verify()
        for (more in listOf("permitsUniversalTransfer", "enableInternalTransfer", "enableFutures", "enableEarnTrade")) {
            key(""""$more":true""")
            assertThrows(more, Exchanges.KeyNotReadOnly::class.java) {
                Exchanges.client(Exchanges.BINANCE, binance).verify()
            }
        }
    }

    private fun binanceHoldings() {
        answer("/api/v3/time", """{"serverTime":1700000000000}""")
        answer(
            "/api/v3/account",
            """{"balances":[{"asset":"BTC","free":"0.5","locked":"0.25"},{"asset":"LDBTC","free":"1","locked":"0"},""" +
                """{"asset":"ETH","free":"0","locked":"0"},{"asset":"USDT","free":"100","locked":"0"}]}""",
        )
        answer(
            "/sapi/v1/asset/get-funding-asset",
            """[{"asset":"USDT","free":"50","locked":"1","freeze":"2"},{"asset":"SOL","free":"3"}]""",
        )
        answer("/sapi/v1/simple-earn/flexible/position", """{"rows":[{"asset":"BTC","totalAmount":"1"}],"total":1}""")
        answer("/sapi/v1/simple-earn/locked/position", """{"rows":[{"asset":"DOT","amount":"10"}],"total":1}""")
        answer("/api/v3/ticker/price", """[{"symbol":"BTCUSDT","price":"60000"},{"symbol":"LDOUSDT","price":"2"}]""")
        for (path in listOf("onchain-yields/locked/position", "soft-staking/list")) {
            answer("/sapi/v1/$path", """{"rows":[],"total":0}""")
        }
        answer("/sapi/v2/eth-staking/account", "{}")
        answer("/sapi/v1/sol-staking/account", "{}")
    }

    /** What [exchange] holds now, its earn products not read [before]. */
    private fun held(exchange: String, key: Exchanges.Credentials, before: List<EarnReading> = emptyList()) =
        Exchanges.client(exchange, key).holdings(NOW, before)

    @Test fun binanceBalancesAddSpotFundingAndEarnLeavingOutReceiptsAndZeros() {
        binanceHoldings()

        val held = held(Exchanges.BINANCE, binance).balances

        // LDBTC is the receipt for the flexible BTC counted from Simple Earn.
        assertEquals(listOf("BTC" to 1.75, "USDT" to 153.0, "SOL" to 3.0, "DOT" to 10.0), held.toList())
        assertEquals(
            listOf(
                "GET /api/v3/time", "GET /api/v3/account", "GET /api/v3/ticker/price",
                "POST /sapi/v1/asset/get-funding-asset", "GET /sapi/v1/simple-earn/flexible/position",
                "GET /sapi/v1/simple-earn/locked/position", "GET /sapi/v1/onchain-yields/locked/position",
                "GET /sapi/v2/eth-staking/account", "GET /sapi/v1/sol-staking/account",
                "GET /sapi/v1/soft-staking/list",
            ),
            sent.map { "${it.first} ${URI(it.second).path}" },
        )
        assertEquals("true", query(sent[1].second)["omitZeroBalances"])
        assertEquals("100", query(sent[4].second)["size"])
    }

    /** LDO is a coin of its own; LDLDO is the receipt for LDO in Simple Earn. */
    @Test fun aCoinWhoseNameBeginsAsAReceiptsIsKept() {
        binanceHoldings()
        answer(
            "/api/v3/account",
            """{"balances":[{"asset":"LDO","free":"7","locked":"0"},{"asset":"LDLDO","free":"5","locked":"0"}]}""",
        )
        answer("/sapi/v1/asset/get-funding-asset", "[]")
        answer("/sapi/v1/simple-earn/flexible/position", """{"rows":[{"asset":"LDO","totalAmount":"5"}],"total":1}""")

        assertEquals(listOf("LDO" to 12.0, "DOT" to 10.0), held(Exchanges.BINANCE, binance).balances.toList())
    }

    @Test fun binanceEarnThatCannotBeReadKeepsWhatItHeld() {
        binanceHoldings()
        val first = held(Exchanges.BINANCE, binance)
        answer("/sapi/v1/simple-earn/flexible/position", """{"code":-1002,"msg":"unauthorized"}""", status = 401)

        val unknown = held(Exchanges.BINANCE, binance)
        val kept = Exchanges.client(Exchanges.BINANCE, binance).holdings(NOW + 1, first.earn)

        // Only the product that failed is missing, and it is told; the other one is read.
        assertEquals(listOf("BTC" to 0.75, "USDT" to 153.0, "SOL" to 3.0, "DOT" to 10.0), unknown.balances.toList())
        assertEquals(listOf(0L to "-1002", NOW to null), unknown.earn.take(2).map { it.at to it.failure })
        assertEquals(first.balances, kept.balances)
        assertEquals(listOf(NOW to "-1002", NOW + 1 to null), kept.earn.take(2).map { it.at to it.failure })
    }

    @Test fun binancePositionsAreReadPageByPage() {
        binanceHoldings()
        val path = "/sapi/v1/simple-earn/locked/position"
        answers[path] = {
            val page = query(sent.last().second).getValue("current").toInt()
            val rows = List(if (page == 1) 100 else 20) { """{"asset":"DOT","amount":"1"}""" }
            Exchanges.Reply(200, """{"rows":[${rows.joinToString(",")}],"total":120}""")
        }

        assertEquals(120.0, held(Exchanges.BINANCE, binance).balances.getValue("DOT"), 0.0)
        assertEquals(listOf("1", "2"), sent.filter { path in it.second }.map { query(it.second)["current"] })
    }

    /** The answers are those of Binance's documentation. */
    @Test fun binancePositionsTellTheirTerms() {
        binanceHoldings()
        answer(
            "/sapi/v1/simple-earn/flexible/position",
            """{"rows":[{"totalAmount":"75.46","latestAnnualPercentageRate":"0.02599895","asset":"USDT",""" +
                """"cumulativeTotalRewards":"0.45459183","autoSubscribe":true}],"total":1}""",
        )
        answer(
            "/sapi/v1/simple-earn/locked/position",
            """{"rows":[{"positionId":123123,"asset":"AXS","amount":"122.09202928","purchaseTime":1646182276000,""" +
                """"duration":"60","rewardAsset":"AXS","APY":"0.2032","rewardAmt":"5.17181528",""" +
                """"boostRewardAsset":"BNB","totalBoostRewardAmt":"3.98","deliverDate":1651536000000,""" +
                """"autoSubscribe":false}],"total":1}""",
        )

        val (flexible, locked) = held(Exchanges.BINANCE, binance).earn.take(2).map { it.positions.single() }

        assertEquals(listOf(EarnKind.FLEXIBLE, EarnKind.LOCKED), listOf(flexible.kind, locked.kind))
        assertEquals(
            listOf(0.02599895, null, null, true),
            flexible.terms.run { listOf(rate?.yearly, since, until, renews) },
        )
        assertEquals(listOf("USDT" to 0.45459183), flexible.rewards.map { it.asset to it.amount })
        assertEquals(
            listOf(0.2032, 1_646_182_276_000L, 1_651_536_000_000L, false),
            locked.terms.run { listOf(rate?.yearly, since, until, renews) },
        )
        assertEquals(listOf("AXS" to 5.17181528, "BNB" to 3.98), locked.rewards.map { it.asset to it.amount })
    }

    @Test fun binancePricesComeFromUsdtPairsAndStablecoinsAreOneDollar() {
        answer(
            "/api/v3/ticker/price",
            """[{"symbol":"BTCUSDT","price":"60000"},{"symbol":"ETHBTC","price":"0.05"},""" +
                """{"symbol":"DOTUSDT","price":"0"},{"symbol":"SOLUSDT","price":"150"}]""",
        )

        val prices = Exchanges.client(Exchanges.BINANCE, binance).prices(setOf("BTC", "USDC", "DOT", "ETH", "SOL"))

        assertEquals(mapOf("BTC" to 60_000.0, "USDC" to 1.0, "SOL" to 150.0), prices)
        assertEquals(Triple("GET", "https://api.binance.com/api/v3/ticker/price", emptyMap<String, String>()), sent[0])
    }

    @Test fun binanceErrorsSayWhatTheUserCanDo() {
        val cases = listOf(
            Exchanges.Reply(451, "") to "Binance недоступна из вашего региона или сети.",
            Exchanges.Reply(403, "") to "Binance недоступна из вашего региона или сети.",
            Exchanges.Reply(429, "") to "Binance ограничила частоту запросов. Повторите через минуту.",
            Exchanges.Reply(418, "") to "Binance ограничила частоту запросов. Повторите через минуту.",
            Exchanges.Reply(401, """{"code":-2015,"msg":"Invalid API-key"}""") to
                "Ключ не принят. Проверьте API Key и Secret Key.",
            Exchanges.Reply(400, """{"code":-2014,"msg":"API-key format invalid."}""") to
                "Ключ не принят. Проверьте API Key и Secret Key.",
            Exchanges.Reply(400, """{"code":-1021,"msg":"Timestamp outside of the recvWindow."}""") to
                "Время на телефоне расходится с биржей. Включите автоматическое время и повторите.",
            Exchanges.Reply(400, """{"code":-1100,"msg":"Illegal characters"}""") to
                "Binance вернула ошибку (HTTP 400, код -1100): Illegal characters.",
            Exchanges.Reply(500, "oops") to "Binance вернула ошибку (HTTP 500).",
        )
        for ((reply, text) in cases) {
            answers["/api/v3/time"] = { reply }
            val shown = said { Exchanges.client(Exchanges.BINANCE, binance).verify() }
            assertEquals("${reply.status} ${reply.body}", text, shown)
        }
    }

    @Test fun aRequestThatFailsOnTheWaySaysToCheckTheInternet() {
        answers["/api/v3/time"] = { throw IOException("reset") }
        assertEquals(
            "Не удалось соединиться с Binance. Проверьте интернет и повторите.",
            said { Exchanges.client(Exchanges.BINANCE, binance).verify() },
        )

        answers["/api/v5/account/config"] = { throw SocketTimeoutException() }
        assertEquals(
            "OKX не ответила вовремя. Проверьте интернет и повторите.",
            said { Exchanges.client(Exchanges.OKX, okx).verify() },
        )
    }

    @Test fun whatTheConnectionItselfRefusesIsSaidAsItIs() {
        answers["/api/v3/time"] = { throw Exchanges.ExchangeException("Ответ биржи слишком велик.") }
        assertEquals("Ответ биржи слишком велик.", said { Exchanges.client(Exchanges.BINANCE, binance).verify() })
    }

    @Test fun okxRequestsAreSignedWithTheTimeMethodPathAndPassphrase() {
        answer("/api/v5/account/config", """{"code":"0","data":[{"perm":"read_only"}]}""")

        Exchanges.client(Exchanges.OKX, okx).verify()

        val (method, url, headers) = sent.single()
        assertEquals(listOf("GET", "https://www.okx.com/api/v5/account/config"), listOf(method, url))
        val stamp = headers.getValue("OK-ACCESS-TIMESTAMP")
        assertTrue(stamp, Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z""").matches(stamp))
        assertEquals(
            mapOf(
                "OK-ACCESS-KEY" to "key-2",
                "OK-ACCESS-SIGN" to Exchanges.okxSignature(stamp, "GET", "/api/v5/account/config", "", "secret-2"),
                "OK-ACCESS-TIMESTAMP" to stamp,
                "OK-ACCESS-PASSPHRASE" to "pass-2",
            ),
            headers,
        )
    }

    @Test fun anOkxKeyThatCanTradeIsRefused() {
        answer("/api/v5/account/config", """{"code":"0","data":[{"perm":"read_only,trade"}]}""")

        assertEquals(
            "Ключ OKX разрешает не только чтение. Создайте ключ только с разрешением «Чтение» (Read).",
            said { Exchanges.client(Exchanges.OKX, okx).verify() },
        )
    }

    @Test fun okxBalancesAddTradingFundingAndSavings() {
        answer(
            "/api/v5/account/balance",
            """{"code":"0","data":[{"details":[{"ccy":"BTC","cashBal":"0.25"},{"ccy":"ETH","cashBal":"0"}]}]}""",
        )
        answer(
            "/api/v5/asset/balances",
            """{"code":"0","data":[{"ccy":"BTC","bal":"0.5"},{"ccy":"USDT","bal":"10"}]}""",
        )
        answer("/api/v5/finance/savings/balance", """{"code":"0","data":[{"ccy":"USDT","amt":"5"}]}""")
        for (path in listOf("savings/lending-rate-history", "staking-defi/orders-active", "staking-defi/eth/balance")) {
            answer("/api/v5/finance/$path", """{"code":"0","data":[]}""")
        }
        answer("/api/v5/finance/staking-defi/sol/balance", """{"code":"0","data":[]}""")

        assertEquals(listOf("BTC" to 0.75, "USDT" to 15.0), held(Exchanges.OKX, okx).balances.toList())

        answer("/api/v5/finance/savings/balance", """{"code":"50120","msg":"no savings"}""")
        val failed = held(Exchanges.OKX, okx)
        assertEquals(listOf("BTC" to 0.75, "USDT" to 10.0), failed.balances.toList())
        assertEquals(listOf("50120", null, null, null), failed.earn.map { it.failure })
    }

    @Test fun okxErrorsSayWhatTheUserCanDo() {
        val cases = listOf(
            """{"code":"50105","msg":"Passphrase incorrect"}""" to "Неверная фраза-пароль (passphrase) ключа OKX.",
            """{"code":"50111","msg":"Invalid OK-ACCESS-KEY"}""" to "Ключ не принят. Проверьте API Key и Secret Key.",
            """{"code":"50113","msg":"Invalid Sign"}""" to "Ключ не принят. Проверьте API Key и Secret Key.",
            """{"code":"50102","msg":"Timestamp request expired"}""" to
                "Время на телефоне расходится с биржей. Включите автоматическое время и повторите.",
            """{"code":"50011","msg":"Too Many Requests"}""" to
                "OKX ограничила частоту запросов. Повторите через минуту.",
            """{"code":"51000","msg":"Parameter error"}""" to
                "OKX вернула ошибку (HTTP 200, код 51000): Parameter error.",
        )
        for ((body, text) in cases) {
            answer("/api/v5/account/config", body)
            assertEquals(body, text, said { Exchanges.client(Exchanges.OKX, okx).verify() })
        }
    }

    @Test fun okxPricesComeFromUsdtPairs() {
        answer(
            "/api/v5/market/tickers",
            """{"data":[{"instId":"BTC-USDT","last":"60000"},{"instId":"ETH-BTC","last":"0.05"},""" +
                """{"instId":"SOL-USDT","last":"150"}]}""",
        )

        assertEquals(
            mapOf("BTC" to 60_000.0, "DAI" to 1.0),
            Exchanges.client(Exchanges.OKX, okx).prices(setOf("BTC", "DAI", "ETH")),
        )
        assertEquals("https://www.okx.com/api/v5/market/tickers?instType=SPOT", sent.single().second)
    }

    @Test fun aSnapshotListsTheLargestValueFirstAndTheUnpricedLast() {
        val client = object : Exchanges.Client {
            override fun verify() = Unit
            override fun balances() = linkedMapOf("A" to 1.0, "B" to 2.0, "C" to 5.0)
            override fun prices(assets: Set<String>) = mapOf("A" to 10.0, "C" to 1.0)
        }

        val snapshot = Exchanges.load(Exchanges.OKX, client)

        assertEquals(listOf("A", "C", "B"), snapshot.balances.map { it.asset })
        assertEquals(listOf(10.0, 1.0, null), snapshot.balances.map { it.price })
        assertEquals(Exchanges.OKX, snapshot.exchange)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
