package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.KrakenClient
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject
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
 * What the app asks Kraken with a key that may only query funds and what it makes of the answers, from a fake
 * [Exchanges.Http]: the signature, the two checks that the key can neither trade nor withdraw, balances with Kraken's
 * names of its assets, prices and errors. The secret is made up for the tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KrakenClientTest {
    private val real = Exchanges.http

    /** Method, path, headers and the body of each request. */
    private val sent = mutableListOf<Sent>()

    /** The answer to each path, given the form it was sent with; a path without one fails the test. */
    private val answers = HashMap<String, (Map<String, String>) -> Exchanges.Reply>()
    private val secret = Base64.getEncoder().encodeToString(ByteArray(64) { (it * 7 + 3).toByte() })
    private val client get() = Exchanges.client(Exchanges.KRAKEN, Exchanges.Credentials("kraken-key", secret))

    class Sent(val method: String, val path: String, val headers: Map<String, String>, val body: String) {
        val form: Map<String, String> get() = if (body.isEmpty()) emptyMap() else body.split('&').associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
    }

    @Before fun fake() {
        AppLanguage.use(false)
        Exchanges.http = Exchanges.Http { url, method, headers, body ->
            val request = Sent(method, URI(url).path, headers, body)
            sent += request
            answers[request.path]?.invoke(request.form) ?: throw AssertionError("nothing answers $method $url")
        }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun answer(path: String, result: String) {
        answers[path] = { Exchanges.Reply(200, """{"error":[],"result":$result}""") }
    }

    private fun refuse(path: String, error: String) {
        answers[path] = { Exchanges.Reply(200, """{"error":["$error"]}""") }
    }

    private fun said(call: () -> Unit): String? = try {
        call()
        fail("nothing was refused")
        null
    } catch (e: Exchanges.ExchangeException) {
        e.message
    }

    /** A read-only key: its balance shows, and it may neither place an order nor see a withdrawal. */
    private fun readOnly() {
        answer("/0/private/Balance", """{"XXBT":"0.5"}""")
        answer("/0/private/GetApiKeyInfo", """{"api_key_name":"c","permissions":["query-funds","query-ledger"]}""")
        refuse("/0/private/AddOrder", "EGeneral:Permission denied")
        refuse("/0/private/WithdrawInfo", "EGeneral:Permission denied")
    }

    @Test fun theSignatureIsKrakensOwnExample() {
        // The example of Kraken's REST API documentation ("Authentication").
        val secret = "kQH5HW/8p1uGOVjbgWA7FunAmGO8lsSUXNsu3eow76sz84Q18fWxnyRzBHCd3pd5nE9qa99HAZtuZuj6F1huXg=="
        val body = "nonce=1616492376594&ordertype=limit&pair=XBTUSD&price=37500&type=buy&volume=1.25"
        assertEquals(
            "4/dpxb3iT4tp/ZCVEwSnEsLxx0bqyhLpdfOpc6fn7OR8+UClSV5n9E6aSS8MPtnRfp32bAb0nmbRn6H8ndwLUQ==",
            KrakenClient.signature("/0/private/AddOrder", "1616492376594", body, KrakenClient.decodeSecret(secret)),
        )
    }

    @Test fun aReadOnlyKeyIsTakenAfterChecksThatChangeNothing() {
        readOnly()

        client.verify()

        assertEquals(
            listOf("Balance", "GetApiKeyInfo", "AddOrder", "WithdrawInfo").map { "/0/private/$it" },
            sent.map { it.path },
        )
        assertTrue(sent.all { it.method == "POST" })
        assertEquals(setOf("nonce"), sent[1].form.keys)
        val order = sent[2].form
        assertEquals("true", order["validate"])
        assertEquals(
            mapOf(
                "ordertype" to "limit", "type" to "buy", "volume" to "0.0001", "pair" to "XBTUSD", "price" to "1",
                "validate" to "true",
            ),
            order - "nonce",
        )
        assertEquals(
            mapOf("asset" to "XBT", "key" to "coinfolio-read-only-check", "amount" to "0.0001"),
            sent[3].form - "nonce",
        )
        for (request in sent) {
            assertEquals("kraken-key", request.headers["API-Key"])
            assertEquals("application/x-www-form-urlencoded", request.headers["Content-Type"])
            // Signed as Kraken's own example says, computed here apart from the app's code.
            assertEquals(request.path, sign(request.path, request.form.getValue("nonce"), request.body),
                request.headers["API-Sign"])
            assertTrue(request.body, request.body.startsWith("nonce="))
        }
        val nonces = sent.map { it.form.getValue("nonce").toLong() }
        assertEquals(nonces.sorted().distinct(), nonces)
        assertTrue(nonces.toString(), nonces.first() >= System.currentTimeMillis() * 1000 - 60_000_000)
    }

    @Test fun aKeyThatMayTradeOrWithdrawIsRefused() {
        val notReadOnly = "Ключ Kraken разрешает не только просмотр: торговлю, вывод, пополнение или Earn. " +
            "Создайте ключ только с разрешением «Query Funds»."
        val past = listOf(
            "/0/private/AddOrder" to null,
            "/0/private/AddOrder" to "EOrder:Insufficient funds",
            "/0/private/AddOrder" to "EGeneral:Invalid arguments:volume minimum not met",
            "/0/private/WithdrawInfo" to "EFunding:Unknown withdraw key",
            "/0/private/WithdrawInfo" to null,
        )
        for ((path, error) in past) {
            readOnly()
            if (error == null) {
                answer(path, """{"descr":{"order":"buy 0.00010000 XBTUSD @ limit 1.0"}}""")
            } else {
                refuse(path, error)
            }
            assertEquals("$path $error", notReadOnly, said { client.verify() })
        }
    }

    /** What the two trials cannot see: a key that may deposit or lock coins in Earn; Kraken names it. */
    @Test fun aKeyKrakenSaysDoesMoreIsRefusedByItsPermissions() {
        for (more in listOf("add-funds", "earn-funds", "withdraw-funds", "modify-trades", "close-trades")) {
            readOnly()
            answer("/0/private/GetApiKeyInfo", """{"permissions":["query-funds","$more"]}""")
            assertThrows(more, Exchanges.KeyNotReadOnly::class.java) { client.verify() }
        }
        for (reads in listOf("query-open-trades", "query-closed-trades", "export-data", "access-websockets")) {
            readOnly()
            answer("/0/private/GetApiKeyInfo", """{"permissions":["query-funds","$reads"]}""")
            client.verify()
        }
    }

    /** Where Kraken does not name the permissions, the two trials tell as before. */
    @Test fun withoutTheNamesTheTwoTrialsTell() {
        readOnly()
        refuse("/0/private/GetApiKeyInfo", "EGeneral:Unknown method")
        client.verify()
        answer("/0/private/WithdrawInfo", "{}")
        assertThrows(Exchanges.KeyNotReadOnly::class.java) { client.verify() }
    }

    @Test fun aCheckThatSaysNothingAboutThePermissionStopsWithItsError() {
        val cases = listOf(
            "EAPI:Rate limit exceeded" to "Kraken ограничила частоту запросов. Повторите через минуту.",
            "EService:Unavailable" to "Kraken вернула ошибку (HTTP 200, код EService:Unavailable).",
            "EAPI:Invalid nonce" to "Kraken отклонила запрос (Invalid nonce): похоже, этот ключ используется и в " +
                "другой программе. Создайте для Coinfolio отдельный ключ.",
        )
        for ((error, text) in cases) {
            for (path in listOf("/0/private/AddOrder", "/0/private/WithdrawInfo")) {
                readOnly()
                refuse(path, error)
                assertEquals("$path $error", text, said { client.verify() })
            }
        }
    }

    @Test fun errorsSayWhatTheUserCanDo() {
        val refused = "Kraken не приняла ключ. Проверьте API Key и Private Key: нужен ключ с разрешением «Query Funds»."
        val cases = listOf(
            "EAPI:Invalid key" to refused,
            "EAPI:Invalid signature" to refused,
            "EGeneral:Permission denied" to refused,
            "EGeneral:Too many requests" to "Kraken ограничила частоту запросов. Повторите через минуту.",
            "EService:Throttled" to "Kraken ограничила частоту запросов. Повторите через минуту.",
            "EGeneral:Temporary lockout" to "Kraken вернула ошибку (HTTP 200, код EGeneral:Temporary lockout).",
        )
        for ((error, text) in cases) {
            refuse("/0/private/Balance", error)
            assertEquals(error, text, said { client.verify() })
            assertEquals(error, text, said { client.balances() })
        }
        // An answer that is not Kraken's own (HTTP 520 from the network in front of it) is said as elsewhere.
        answers["/0/private/Balance"] = { Exchanges.Reply(520, "<html>") }
        assertEquals("Kraken вернула ошибку (HTTP 520).", said { client.verify() })
    }

    @Test fun aSecretThatIsNotBase64IsRefusedBeforeAnythingIsSent() {
        val format = "Private Key от Kraken не распознан. Вставьте его целиком, как его показала Kraken."
        for (pasted in listOf("не ключ", "", "   ", "abc*def")) {
            val credentials = Exchanges.Credentials("k", pasted)
            assertEquals(pasted, format, said { Exchanges.client(Exchanges.KRAKEN, credentials) })
        }
        assertTrue(sent.isEmpty())
        // Pasted over two lines, it is the same key.
        val split = secret.chunked(40).joinToString("\n ")
        assertEquals(
            Base64.getDecoder().decode(secret).toList(),
            KrakenClient.decodeSecret(split).toList(),
        )
    }

    @Test fun balancesAreNamedAsElsewhereAndAddedUp() {
        answer(
            "/0/public/Assets",
            names(
                "XXBT" to "XBT", "ZUSD" to "USD", "ZEUR" to "EUR", "XETH" to "ETH", "XXDG" to "XDG", "ETH2" to "ETH2",
                "DOT" to "DOT", "ZETA" to "ZETA", "USDC" to "USDC", "DOT.S" to "DOT.S",
            ),
        )
        answer(
            "/0/private/Balance",
            """{"XXBT":"0.5","XBT.F":"0.1","ZUSD":"100.25","ZEUR":"50","XETH":"2","ETH2.S":"1","DOT.S":"10",""" +
                """"XXDG":"1000","USDC.M":"5","ZETA":"7","SOL":"0","ADA":"","KFEE":"-1"}""",
        )

        val held = client.balances()

        assertEquals(
            mapOf(
                "BTC" to 0.6, "USD" to 100.25, "EUR" to 50.0, "ETH" to 3.0, "DOT" to 10.0, "DOGE" to 1000.0,
                "USDC" to 5.0, "ZETA" to 7.0,
            ),
            held.mapValues { Math.round(it.value * 1e8) / 1e8 },
        )
        assertEquals(listOf("/0/private/Balance", "/0/public/Assets"), sent.map { it.path })
        assertEquals(listOf("POST", "GET"), sent.map { it.method })
        assertTrue(sent[1].headers.isEmpty())
    }

    /** Kraken's names of 2026-12-28 of what is staked for a term; elsewhere a digit is a part of the coin's name. */
    @Test fun theDaysOfATermAreNoPartOfTheName() {
        val named = mapOf(
            "DOT28.S" to "DOT", "SOL03.S" to "SOL", "ATOM21.S" to "ATOM", "MATIC04.S" to "MATIC", "ETH2.S" to "ETH",
            "FLOWH.S" to "FLOWH", "USDT0" to "USDT0", "USDT0.TEMPO" to "USDT0", "ETH.INK" to "ETH", "DOT.P" to "DOT",
        )
        assertEquals(named, named.mapValues { (code, _) -> KrakenClient.asset(code, mapOf("XETH" to "ETH")) })
    }

    @Test fun pricesComeFromThePublicPairs() {
        answer(
            "/0/public/Assets",
            names(
                "XXBT" to "XBT", "ZUSD" to "USD", "ZEUR" to "EUR", "ZJPY" to "JPY", "XETH" to "ETH", "SOL" to "SOL",
                "ABC" to "ABC", "USDT" to "USDT",
            ),
        )
        answer(
            "/0/public/AssetPairs",
            JSONObject()
                .put("XXBTZUSD", pair("XBTUSD", "XXBT", "ZUSD"))
                .put("XXBTZJPY", pair("XBTJPY", "XXBT", "ZJPY"))
                .put("XETHZUSD", pair("ETHUSD", "XETH", "ZUSD"))
                .put("XETHUSDT", pair("ETHUSDT", "XETH", "USDT"))
                .put("SOLUSDT", pair("SOLUSDT", "SOL", "USDT"))
                .put("ZEURZUSD", pair("EURUSD", "ZEUR", "ZUSD"))
                .put("ABCXBT", pair("ABCXBT", "ABC", "XXBT"))
                .put("ZEROUSD", pair("ZEROUSD", "ZERO", "ZUSD"))
                .toString(),
        )
        answer(
            "/0/public/Ticker",
            JSONObject()
                .put("XXBTZUSD", last("50000.0"))
                .put("XXBTZJPY", last("7500000"))
                .put("XETHZUSD", last("3000.5"))
                .put("XETHUSDT", last("2999"))
                .put("SOLUSDT", last("150"))
                // Kraken may key a ticker by the pair's other name.
                .put("EURUSD", last("1.1"))
                .put("ABCXBT", last("0.0001"))
                .put("ZEROUSD", last("0"))
                .toString(),
        )

        val prices = client.prices(setOf("BTC", "ETH", "SOL", "EUR", "JPY", "ABC", "USD", "USDC", "ZERO", "NONE"))

        assertEquals(
            mapOf(
                "BTC" to 50000.0, "ETH" to 3000.5, "SOL" to 150.0, "EUR" to 1.1, "JPY" to 50000.0 / 7500000,
                "ABC" to 5.0, "USD" to 1.0, "USDC" to 1.0,
            ),
            prices,
        )
        assertTrue(sent.all { it.method == "GET" && it.headers.isEmpty() })
    }

    @Test fun krakenIsOneOfTheExchanges() {
        assertEquals("Kraken", Exchanges.title(Exchanges.KRAKEN))
        assertTrue(Exchanges.ALL.contains("kraken"))
        assertTrue(Exchanges.client(Exchanges.KRAKEN, Exchanges.Credentials("k", secret)) is KrakenClient)
    }

    companion object {
        /** Kraken's assets: each code with its own name ("altname"). */
        fun names(vararg codes: Pair<String, String>): String =
            codes.fold(JSONObject()) { all, (code, name) -> all.put(code, JSONObject().put("altname", name)) }
                .toString()

        fun pair(altname: String, base: String, quote: String): JSONObject =
            JSONObject().put("altname", altname).put("base", base).put("quote", quote)

        fun last(price: String): JSONObject =
            JSONObject().put("c", JSONArray().put(price).put("1.0"))

        /** Kraken's API-Sign, as its documentation computes it. */
        private fun sign(path: String, nonce: String, body: String): String {
            val secret = Base64.getDecoder().decode(
                Base64.getEncoder().encodeToString(ByteArray(64) { (it * 7 + 3).toByte() }),
            )
            val mac = Mac.getInstance("HmacSHA512")
            mac.init(SecretKeySpec(secret, "HmacSHA512"))
            val hash = MessageDigest.getInstance("SHA-256").digest((nonce + body).toByteArray())
            return Base64.getEncoder().encodeToString(mac.doFinal(path.toByteArray() + hash))
        }
    }
}
