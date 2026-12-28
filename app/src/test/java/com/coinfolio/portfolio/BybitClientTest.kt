package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.BybitClient
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.holdings
import java.net.URI
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the app asks Bybit with a read-only key and what it makes of the answers, from a fake [Exchanges.Http]:
 * signed requests, the read-only check, balances of the unified, funding and Earn accounts, prices, and errors.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BybitClientTest {
    private val real = Exchanges.http
    private val sent = mutableListOf<Triple<String, String, Map<String, String>>>()

    /** The answer to each path, given the query it was asked with; a path without one fails the test. */
    private val answers = HashMap<String, (String) -> Exchanges.Reply>()
    private val key = Exchanges.Credentials("key-3", "secret-3")
    private val client get() = Exchanges.client(Exchanges.BYBIT, key)

    @Before fun fake() {
        AppLanguage.use(false)
        Exchanges.http = Exchanges.Http { url, method, headers, _ ->
            sent += Triple(method, url, headers)
            val uri = URI(url)
            answers[uri.path]?.invoke(uri.rawQuery ?: "") ?: throw AssertionError("nothing answers $method $url")
        }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun answer(path: String, result: String) {
        answers[path] = { Exchanges.Reply(200, """{"retCode":0,"retMsg":"OK","result":$result}""") }
    }

    private fun time() = answers.put("/v5/market/time") {
        Exchanges.Reply(200, """{"retCode":0,"retMsg":"OK","result":{},"time":1700000000000}""")
    }

    private fun said(call: () -> Unit): String? = try {
        call()
        fail("nothing was refused")
        null
    } catch (e: Exchanges.ExchangeException) {
        e.message
    }

    @Test fun theSignatureIsTheHmacOfTimeKeyWindowAndQuery() {
        // Worked out apart from the app: HMAC-SHA256 of "1700000000000" + "key-3" + "10000" with "secret-3".
        assertEquals(
            "2f504bfe46006721f9be997f14b5ec7d98340ac01d28ef373b0d83b4793c9178",
            BybitClient.signature("1700000000000", "key-3", "", "secret-3"),
        )
    }

    @Test fun onlyAKeyBybitCallsReadOnlyIsAccepted() {
        assertTrue(BybitClient.readOnly(JSONObject("""{"readOnly":1,"permissions":{"Spot":[],"Wallet":[]}}""")))
        assertTrue(BybitClient.readOnly(JSONObject("""{"readOnly":1}""")))
        assertFalse(BybitClient.readOnly(JSONObject("""{"readOnly":0,"permissions":{"Spot":["SpotTrade"]}}""")))
        assertFalse(BybitClient.readOnly(JSONObject("""{"permissions":{}}""")))
        assertFalse(BybitClient.readOnly(JSONObject("""{"readOnly":1,"permissions":{"Wallet":["Withdraw"]}}""")))
    }

    @Test fun theKeyIsCheckedWithASignedRequestAtTheServersTime() {
        time()
        answer("/v5/user/query-api", """{"readOnly":1,"permissions":{"Wallet":["AccountTransfer"]}}""")

        client.verify()

        assertEquals(listOf("GET", "GET"), sent.map { it.first })
        assertEquals("https://api.bybit.com/v5/market/time", sent[0].second)
        val (_, url, headers) = sent[1]
        assertEquals("https://api.bybit.com/v5/user/query-api", url)
        val stamp = headers.getValue("X-BAPI-TIMESTAMP")
        assertTrue(stamp, Math.abs(stamp.toLong() - 1_700_000_000_000) < 60_000)
        assertEquals("key-3", headers["X-BAPI-API-KEY"])
        assertEquals("10000", headers["X-BAPI-RECV-WINDOW"])
        assertEquals("2", headers["X-BAPI-SIGN-TYPE"])
        assertEquals(BybitClient.signature(stamp, "key-3", "", "secret-3"), headers["X-BAPI-SIGN"])
    }

    @Test fun aKeyThatCanTradeIsRefused() {
        time()
        answer("/v5/user/query-api", """{"readOnly":0,"permissions":{"Spot":["SpotTrade"]}}""")
        assertEquals(
            "Ключ Bybit разрешает не только чтение. Создайте ключ с разрешением «Только чтение» (Read-Only).",
            said { client.verify() },
        )
    }

    private fun holdings() {
        time()
        answer(
            "/v5/account/wallet-balance",
            """{"list":[{"accountType":"UNIFIED","coin":[{"coin":"BTC","walletBalance":"0.5"},""" +
                """{"coin":"USDT","walletBalance":"100.25"},{"coin":"XRP","walletBalance":"0"}]}]}""",
        )
        answer(
            "/v5/asset/transfer/query-account-coins-balance",
            """{"accountType":"FUND","balance":[{"coin":"USDT","walletBalance":"50"},""" +
                """{"coin":"ETH","walletBalance":"2"},{"coin":"DOGE","walletBalance":""}]}""",
        )
        answer("/v5/earn/product", """{"list":[]}""")
        answer("/v5/earn/fixed-term/position", """{"list":[]}""")
    }

    @Test fun balancesAddTheUnifiedFundingAndEarnAccounts() {
        holdings()
        answers["/v5/earn/position"] = { query ->
            val coin = if (query == "category=FlexibleSaving") "USDT" else "ETH"
            Exchanges.Reply(200, """{"retCode":0,"result":{"list":[{"coin":"$coin","amount":"1.5"}]}}""")
        }

        assertEquals(
            listOf("BTC" to 0.5, "USDT" to 151.75, "ETH" to 3.5),
            client.holdings(NOW, emptyList()).balances.toList(),
        )
        assertEquals(
            listOf(
                "/v5/market/time",
                "/v5/account/wallet-balance?accountType=UNIFIED",
                "/v5/asset/transfer/query-account-coins-balance?accountType=FUND",
                "/v5/earn/position?category=FlexibleSaving",
                "/v5/earn/product?category=FlexibleSaving&coin=USDT",
                "/v5/earn/position?category=OnChain",
                "/v5/earn/product?category=OnChain&coin=ETH",
                "/v5/earn/fixed-term/position",
            ),
            sent.map { it.second.removePrefix("https://api.bybit.com") },
        )
        val earn = sent[3].third
        assertEquals(
            BybitClient.signature(earn.getValue("X-BAPI-TIMESTAMP"), "key-3", "category=FlexibleSaving", "secret-3"),
            earn["X-BAPI-SIGN"],
        )
    }

    @Test fun aKeyWithoutEarnsPermissionSaysSo() {
        holdings()
        answers["/v5/earn/position"] = {
            Exchanges.Reply(200, """{"retCode":10005,"retMsg":"Permission denied","result":{}}""")
        }
        answers["/v5/earn/fixed-term/position"] = answers.getValue("/v5/earn/position")
        val held = client.holdings(NOW, emptyList())
        assertEquals(listOf("BTC" to 0.5, "USDT" to 150.25, "ETH" to 2.0), held.balances.toList())
        assertEquals(List(3) { BybitClient.NO_PERMISSION }, held.earn.map { it.failure })
    }

    @Test fun anAccountWithoutAProductHasNothingInIt() {
        holdings()
        answers["/v5/earn/position"] = { query ->
            if (query == "category=OnChain") {
                Exchanges.Reply(200, """{"retCode":180024,"retMsg":"Not available in your region","result":{}}""")
            } else {
                Exchanges.Reply(
                    200,
                    """{"retCode":0,"result":{"list":[{"coin":"BTC","amount":"0.1","totalPnl":"0.00002",""" +
                        """"claimableYield":"0","settlementTime":"1744675200000","autoReinvest":"Enable"},""" +
                        """{"coin":"DOGE","amount":"0"}]}}""",
                )
            }
        }

        val (flexible, staking) = client.holdings(NOW, emptyList()).earn

        assertEquals(listOf(NOW to null, NOW to null), listOf(flexible, staking).map { it.at to it.failure })
        assertEquals(0, staking.positions.size)
        val position = flexible.positions.single()
        assertEquals(listOf("BTC", 0.1), listOf(position.asset, position.amount))
        assertEquals(listOf(null, true), position.terms.run { listOf(until, renews) })
        assertEquals(0.00002, position.rewards.single().amount, 0.0)
    }

    @Test fun pricesComeFromUsdtPairsAndStablecoinsAreOneDollar() {
        answer(
            "/v5/market/tickers",
            """{"category":"spot","list":[{"symbol":"BTCUSDT","lastPrice":"60000"},""" +
                """{"symbol":"ETHBTC","lastPrice":"0.05"},{"symbol":"SOLUSDT","lastPrice":"0"}]}""",
        )
        assertEquals(
            mapOf("BTC" to 60_000.0, "USDC" to 1.0),
            client.prices(setOf("BTC", "USDC", "ETH", "SOL")),
        )
        assertEquals("https://api.bybit.com/v5/market/tickers?category=spot", sent.single().second)
        assertTrue(sent.single().third.isEmpty())
    }

    @Test fun errorsSayWhatTheUserCanDo() {
        val refused = "Ключ не принят. Проверьте API Key и Secret Key."
        val cases = listOf(
            """{"retCode":10003,"retMsg":"API key is invalid."}""" to refused,
            """{"retCode":10004,"retMsg":"error sign!"}""" to refused,
            """{"retCode":10010,"retMsg":"Unmatched IP"}""" to refused,
            """{"retCode":33004,"retMsg":"api key expire"}""" to refused,
            """{"retCode":10002,"retMsg":"invalid request, please check your server timestamp"}""" to
                "Время на телефоне расходится с биржей. Включите автоматическое время и повторите.",
            """{"retCode":10006,"retMsg":"Too many visits!"}""" to
                "Bybit ограничила частоту запросов. Повторите через минуту.",
            """{"retCode":10001,"retMsg":"params error"}""" to
                "Bybit вернула ошибку (HTTP 200, код 10001): params error.",
        )
        for ((body, text) in cases) {
            time()
            answers["/v5/user/query-api"] = { Exchanges.Reply(200, body) }
            assertEquals(body, text, said { client.verify() })
        }
        answers["/v5/market/time"] = { Exchanges.Reply(403, "<html>The request could not be satisfied</html>") }
        assertEquals("Bybit недоступна из вашего региона или сети.", said { client.verify() })
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
