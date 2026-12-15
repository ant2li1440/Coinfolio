package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.CoinbaseClient
import com.coinfolio.portfolio.data.Exchanges
import java.math.BigInteger
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.random.Random
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
 * What the app asks Coinbase with a read-only ECDSA key and what it makes of the answers, from a fake
 * [Exchanges.Http]: the private key as Coinbase gives it, the signed token, the permissions check, balances over
 * pages, prices and errors. The keys are made anew by each run: no real key is in the tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CoinbaseClientTest {
    private val real = Exchanges.http
    private val sent = mutableListOf<Triple<String, String, Map<String, String>>>()

    /** The answer to each path, given the query it was asked with; a path without one fails the test. */
    private val answers = HashMap<String, (String) -> Exchanges.Reply>()
    private val pair: KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val name = "organizations/org-1/apiKeys/key-1"
    private val key get() = Exchanges.Credentials(name, pem(pair))
    private val client get() = Exchanges.client(Exchanges.COINBASE, key)

    @Before fun fake() {
        AppLanguage.use(false)
        Exchanges.http = Exchanges.Http { url, method, headers ->
            sent += Triple(method, url, headers)
            val uri = URI(url)
            answers[uri.path]?.invoke(uri.rawQuery ?: "") ?: throw AssertionError("nothing answers $method $url")
        }
    }

    @After fun restore() {
        Exchanges.http = real
    }

    private fun answer(path: String, body: String) {
        answers["/api/v3/brokerage$path"] = { Exchanges.Reply(200, body) }
    }

    private fun time() = answer("/time", """{"iso":"2023-11-14T22:13:20Z","epochSeconds":"1700000000"}""")

    private fun said(call: () -> Unit): String? = try {
        call()
        fail("nothing was refused")
        null
    } catch (e: Exchanges.ExchangeException) {
        e.message
    }

    private fun part(token: String, n: Int) = Base64.getUrlDecoder().decode(token.split('.')[n])

    private fun claims(token: String) = JSONObject(String(part(token, 1)))

    @Test fun theTokenIsSignedWithTheKeyAndNamesItsRequest() {
        val uri = "GET api.coinbase.com/api/v3/brokerage/accounts"
        val token = CoinbaseClient.token(name, CoinbaseClient.privateKey(pem(pair)), uri, 1_700_000_000, "n0")

        val header = JSONObject(String(part(token, 0)))
        assertEquals("ES256", header.getString("alg"))
        assertEquals(name, header.getString("kid"))
        assertEquals("n0", header.getString("nonce"))
        assertEquals("JWT", header.getString("typ"))
        val claims = claims(token)
        assertEquals(name, claims.getString("sub"))
        assertEquals("cdp", claims.getString("iss"))
        assertEquals(1_700_000_000L, claims.getLong("nbf"))
        assertEquals(1_700_000_120L, claims.getLong("exp"))
        assertEquals(uri, claims.getString("uri"))
        assertEquals(3, token.split('.').size)
        // The JWT form of ES256 (r and s, 32 bytes each), checked by Java's own implementation of that form.
        val check = Signature.getInstance("SHA256withECDSAinP1363Format")
        check.initVerify(pair.public)
        check.update(token.substringBeforeLast('.').toByteArray())
        assertEquals(64, part(token, 2).size)
        assertTrue(check.verify(part(token, 2)))
    }

    @Test fun theKeyIsReadHoweverItsLinesWerePasted() {
        val pem = pem(pair)
        val value = (pair.private as ECPrivateKey).s
        for (pasted in listOf(pem, pem.replace("\n", ""), pem.replace("\n", " "), pem.replace("\n", "\\n"),
            "  \n$pem\n  ")) {
            assertEquals(pasted, value, (CoinbaseClient.privateKey(pasted) as ECPrivateKey).s)
        }
    }

    @Test fun onlyCoinbasesEcdsaKeyIsTaken() {
        val format = "Закрытый ключ Coinbase не распознан. Вставьте его целиком, вместе со строками " +
            "«-----BEGIN EC PRIVATE KEY-----» и «-----END EC PRIVATE KEY-----»."
        val ed25519 = "Это ключ Ed25519, а Coinfolio пока принимает ключи Coinbase только типа ECDSA. " +
            "Создайте новый ключ и в «Advanced Settings» выберите алгоритм подписи ECDSA."
        for (size in listOf(64, 32)) {
            val raw = Base64.getEncoder().encodeToString(Random.nextBytes(size))
            assertEquals(ed25519, said { CoinbaseClient.privateKey(raw) })
        }
        // Another curve with a value just as long (secp256k1), a key in another form, and no key at all.
        val k1 = byteArrayOf(0x30, 0x2e, 0x02, 0x01, 0x01, 0x04, 0x20) + ByteArray(32) { 7 } +
            byteArrayOf(0xa0.toByte(), 0x07, 0x06, 0x05, 0x2b, 0x81.toByte(), 0x04, 0x00, 0x0a)
        val others = listOf(
            armour(k1),
            armour(sec1(pair).also { it[0] = 0x31 }),
            armour(pair.private.encoded).replace("EC PRIVATE KEY", "PRIVATE KEY"),
            armour(pair.private.encoded),
            "-----BEGIN EC PRIVATE KEY-----не ключ-----END EC PRIVATE KEY-----",
            "secret",
            Base64.getEncoder().encodeToString(Random.nextBytes(48)),
        )
        for (other in others) assertEquals(other, format, said { CoinbaseClient.privateKey(other) })
        // Refused before anything is sent.
        assertEquals(format, said { Exchanges.client(Exchanges.COINBASE, Exchanges.Credentials(name, "secret")) })
        assertTrue(sent.isEmpty())
    }

    @Test fun aSignatureGoesFromDerToItsTwoHalves() {
        // r with the zero DER puts before a high first byte, s one byte short: each lands at the end of its half.
        val r = ByteArray(32) { (0x80 + it).toByte() }
        val s = ByteArray(31) { (it + 1).toByte() }
        val der = byteArrayOf(0x30, 68, 0x02, 33, 0) + r + byteArrayOf(0x02, 31) + s
        assertArrayEquals(r + byteArrayOf(0) + s, CoinbaseClient.raw(der))
    }

    @Test fun theKeyIsCheckedAtTheServersTimeWithAViewOnlyKey() {
        time()
        answer(
            "/key_permissions",
            """{"can_view":true,"can_trade":false,"can_transfer":false,"portfolio_type":"DEFAULT"}""",
        )

        client.verify()

        assertEquals(
            listOf("/time", "/key_permissions"),
            sent.map { it.second.removePrefix("https://api.coinbase.com/api/v3/brokerage") },
        )
        assertEquals(listOf("GET", "GET"), sent.map { it.first })
        assertTrue(sent[0].third.isEmpty())
        val bearer = sent[1].third.getValue("Authorization")
        assertTrue(bearer, bearer.startsWith("Bearer "))
        val claims = claims(bearer.removePrefix("Bearer "))
        assertTrue(claims.toString(), claims.getLong("nbf") - 1_700_000_000 in 0..5)
        assertEquals("GET api.coinbase.com/api/v3/brokerage/key_permissions", claims.getString("uri"))
    }

    @Test fun aKeyThatCanDoMoreThanViewIsRefused() {
        assertTrue(CoinbaseClient.readOnly(JSONObject("""{"can_view":true,"can_trade":false,"can_transfer":false}""")))
        assertTrue(CoinbaseClient.readOnly(JSONObject("""{"can_view":true}""")))
        val more = listOf(
            """{"can_view":true,"can_trade":true,"can_transfer":false}""",
            """{"can_view":true,"can_trade":false,"can_transfer":true}""",
            """{"can_view":false,"can_trade":false,"can_transfer":false}""",
            """{}""",
        )
        for (permissions in more) {
            assertFalse(permissions, CoinbaseClient.readOnly(JSONObject(permissions)))
            time()
            answer("/key_permissions", permissions)
            assertEquals(
                "Ключ Coinbase разрешает не только просмотр. Создайте ключ только с разрешением «View».",
                said { client.verify() },
            )
        }
    }

    @Test fun balancesAddEveryAccountPageByPageWithWhatIsOnHold() {
        time()
        answers["/api/v3/brokerage/accounts"] = { query ->
            val body = if (query == "limit=250") {
                """{"accounts":[""" + account("BTC", "0.5", "0.1") + "," + account("USD", "100", "0") + "," +
                    account("ETH", "0", "0") + """],"has_next":true,"cursor":"c/2=","size":3}"""
            } else {
                """{"accounts":[""" + account("BTC", "0.25", "0") + "," + account("SOL", "3", "") +
                    """],"has_next":false,"cursor":"end","size":2}"""
            }
            Exchanges.Reply(200, body)
        }

        val balances = client.balances()

        assertEquals(listOf("BTC", "USD", "SOL"), balances.keys.toList())
        assertEquals(0.85, balances.getValue("BTC"), 1e-12)
        assertEquals(100.0, balances.getValue("USD"), 0.0)
        assertEquals(3.0, balances.getValue("SOL"), 0.0)
        assertEquals(
            listOf("/time", "/accounts?limit=250", "/accounts?limit=250&cursor=c%2F2%3D"),
            sent.map { it.second.removePrefix("https://api.coinbase.com/api/v3/brokerage") },
        )
        // Each request has a token of its own, which names the path alone, never the query.
        val tokens = sent.drop(1).map { it.third.getValue("Authorization").removePrefix("Bearer ") }
        assertEquals(
            listOf("GET api.coinbase.com/api/v3/brokerage/accounts"),
            tokens.map { claims(it).getString("uri") }.distinct(),
        )
        val nonces = tokens.map { JSONObject(String(part(it, 0))).getString("nonce") }
        assertEquals(nonces.toString(), 2, nonces.distinct().size)
        assertTrue(nonces.toString(), nonces.all { it.matches(Regex("[0-9a-f]{32}")) })
    }

    @Test fun pagesEndWithoutACursorAndAtTheLatestAfterForty() {
        time()
        answers["/api/v3/brokerage/accounts"] = {
            Exchanges.Reply(200, """{"accounts":[${account("BTC", "1", "0")}],"has_next":true,"cursor":""}""")
        }
        assertEquals(mapOf("BTC" to 1.0), client.balances())
        assertEquals(2, sent.size)

        sent.clear()
        answers["/api/v3/brokerage/accounts"] = {
            Exchanges.Reply(200, """{"accounts":[${account("BTC", "1", "0")}],"has_next":true,"cursor":"x"}""")
        }
        assertEquals(mapOf("BTC" to 40.0), client.balances())
        assertEquals(41, sent.size)
    }

    private fun account(currency: String, available: String, hold: String) =
        """{"uuid":"u-$currency","currency":"$currency","available_balance":{"value":"$available",""" +
            """"currency":"$currency"},"hold":{"value":"$hold","currency":"$currency"},"type":"ACCOUNT_TYPE_CRYPTO"}"""

    @Test fun pricesComeInDollarsOrThroughBitcoin() {
        answer(
            "/market/products",
            """{"products":[""" + listOf(
                "BTC-USD" to "50000", "BTC-USDC" to "49990", "ETH-USDC" to "3000", "ETH-USDT" to "2990",
                "SOL-USDT" to "150", "BTC-EUR" to "40000", "DOGE-USD" to "", "XRP-USD" to "0", "ADA-BTC" to "0.00001",
            ).joinToString(",") { (id, price) -> """{"product_id":"$id","price":"$price"}""" } +
                """],"num_products":9}""",
        )

        assertEquals(
            mapOf("BTC" to 50_000.0, "ETH" to 3000.0, "SOL" to 150.0, "EUR" to 1.25, "USDC" to 1.0, "USD" to 1.0),
            client.prices(setOf("BTC", "ETH", "SOL", "EUR", "USDC", "USD", "DOGE", "XRP", "ADA", "GBP")),
        )
        assertEquals(
            "https://api.coinbase.com/api/v3/brokerage/market/products?product_type=SPOT",
            sent.single().second,
        )
        assertTrue(sent.single().third.isEmpty())
    }

    @Test fun errorsSayWhatTheUserCanDo() {
        val refused = "Coinbase не приняла ключ. Проверьте имя ключа (API Key Name) и закрытый ключ (Private Key): " +
            "нужен ключ ECDSA с разрешением «View»."
        val cases = listOf(
            Exchanges.Reply(401, "Unauthorized\n") to refused,
            Exchanges.Reply(403, """{"error":"PERMISSION_DENIED","code":7,"message":"Missing required scopes"}""") to
                refused,
            Exchanges.Reply(429, """{"error":"RESOURCE_EXHAUSTED","code":8,"message":"Too many requests"}""") to
                "Coinbase ограничила частоту запросов. Повторите через минуту.",
            Exchanges.Reply(500, """{"error":"INTERNAL","code":13,"message":"boom"}""") to
                "Coinbase вернула ошибку (HTTP 500, код 13): boom.",
        )
        for ((reply, text) in cases) {
            time()
            answers["/api/v3/brokerage/key_permissions"] = { reply }
            assertEquals(reply.body, text, said { client.verify() })
        }
    }

    companion object {
        /** [keys]'s private key as Coinbase gives it: SEC1 "EC PRIVATE KEY" with the curve and the public point. */
        fun pem(keys: KeyPair) = armour(sec1(keys))

        private fun sec1(keys: KeyPair): ByteArray {
            val point = (keys.public as ECPublicKey).w
            return bytes("30770201010420") + fixed((keys.private as ECPrivateKey).s) +
                bytes("a00a06082a8648ce3d030107a144034200") +
                byteArrayOf(4) + fixed(point.affineX) + fixed(point.affineY)
        }

        private fun fixed(n: BigInteger) =
            n.toByteArray().takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }

        private fun armour(der: ByteArray) = "-----BEGIN EC PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END EC PRIVATE KEY-----\n"

        private fun bytes(hex: String) =
            ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }
}
