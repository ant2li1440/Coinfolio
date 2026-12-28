package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.Exchanges.COINBASE
import com.coinfolio.portfolio.data.Exchanges.Credentials
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.Exchanges.KeyNotReadOnly
import com.coinfolio.portfolio.data.Exchanges.STABLE
import com.coinfolio.portfolio.data.Exchanges.request
import com.coinfolio.portfolio.domain.UserTexts
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

private const val COINBASE_HOST = "api.coinbase.com"
private const val BROKERAGE = "/api/v3/brokerage"
private const val TOKEN_SECONDS = 120L
private const val PAGE = 250
private const val MAX_PAGES = 40
private const val MILLIS = 1000L
private const val NONCE_BYTES = 16
private const val PART = 32
private const val HEX = 16
private const val SEQUENCE: Byte = 0x30

/** PKCS#8 of a P-256 key holding only its private value, which follows. */
private val PKCS8_START = bytes("3041020100301306072a8648ce3d020106082a8648ce3d030107042730250201010420")

/**
 * Coinbase (Advanced Trade) with a read-only CDP key, of the Ed25519 or the ECDSA kind: every account of the key's
 * portfolio, at USD prices of the public spot products. Each request carries its own token (a JWT, EdDSA or ES256)
 * signed on the phone and good for two minutes; the key itself never leaves the phone.
 */
internal class CoinbaseClient(private val c: Credentials) : Exchanges.Client {
    /** Read before anything is sent: what is not a Coinbase key is refused without a request. */
    private val key = signingKey(c.secret)
    private var offset = 0L
    private var synced = false

    private fun syncClock() {
        val time = JSONObject(request("https://$COINBASE_HOST$BROKERAGE/time", "GET", emptyMap(), COINBASE))
        val server = time.optString("epochSeconds").toLongOrNull() ?: 0L
        if (server > 0) offset = server - System.currentTimeMillis() / MILLIS
        synced = true
    }

    /** A signed GET of [path] with [query]: the token names the method, host and path, not the query. */
    private fun signed(path: String, query: String = ""): JSONObject {
        if (!synced) syncClock()
        val token = token(c.key, key, "GET $COINBASE_HOST$path", System.currentTimeMillis() / MILLIS + offset, nonce())
        val url = "https://$COINBASE_HOST$path" + (if (query.isEmpty()) "" else "?$query")
        return JSONObject(request(url, "GET", mapOf("Authorization" to "Bearer $token"), COINBASE))
    }

    override fun verify() {
        if (!readOnly(signed("$BROKERAGE/key_permissions"))) {
            throw KeyNotReadOnly(UserTexts.get(R.string.exchange_coinbase_not_read_only))
        }
    }

    /** Each account's available amount and the amount on hold, page after page. */
    override fun balances(): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        var cursor = ""
        for (ignored in 1..MAX_PAGES) {
            val query = "limit=$PAGE" + (if (cursor.isEmpty()) "" else "&cursor=" + enc(cursor))
            val answer = signed("$BROKERAGE/accounts", query)
            out.add(answer.optJSONArray("accounts"))
            cursor = answer.optString("cursor")
            if (!answer.optBoolean("has_next") || cursor.isEmpty()) break
        }
        return out
    }

    private fun MutableMap<String, Double>.add(accounts: JSONArray?) {
        val rows = accounts ?: JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val asset = row.optString("currency")
            val held = amount(row, "available_balance") + amount(row, "hold")
            if (asset.isNotEmpty() && held > 0 && held.isFinite()) this[asset] = (this[asset] ?: 0.0) + held
        }
    }

    private fun amount(row: JSONObject, name: String) = row.optJSONObject(name)?.number("value") ?: 0.0

    /**
     * USD prices from the public spot products: a coin's pair with USD, else with USDC or USDT; a currency that is only
     * ever paid with (EUR, GBP) through bitcoin, as BTC-USD over BTC-EUR. Stablecoins are at 1.
     */
    override fun prices(assets: Set<String>): Map<String, Double> {
        val body = request("https://$COINBASE_HOST$BROKERAGE/market/products?product_type=SPOT", "GET", emptyMap(),
            COINBASE)
        val products = JSONObject(body).optJSONArray("products") ?: JSONArray()
        val pairs = HashMap<String, Double>()
        for (i in 0 until products.length()) {
            val p = products.optJSONObject(i) ?: continue
            val price = p.optString("price").toDoubleOrNull()
            if (price != null && price > 0 && price.isFinite()) pairs[p.optString("product_id")] = price
        }
        return assets.mapNotNull { a -> price(a, pairs)?.let { a to it } }.toMap()
    }

    private fun price(asset: String, pairs: Map<String, Double>): Double? {
        if (asset in STABLE) return 1.0
        val direct = QUOTES.firstNotNullOfOrNull { pairs["$asset-$it"] }
        val viaBitcoin = pairs["BTC-USD"]?.let { usd -> pairs["BTC-$asset"]?.let { usd / it } }
        return direct ?: viaBitcoin
    }

    companion object {
        private val QUOTES = listOf("USD", "USDC", "USDT")
        private val PEM =
            Regex("-----BEGIN EC PRIVATE KEY-----(.*?)-----END EC PRIVATE KEY-----", RegexOption.DOT_MATCHES_ALL)

        /** SEC1 "ECPrivateKey" of version 1 up to its 32-byte private value. */
        private val SEC1_START = byteArrayOf(0x02, 0x01, 0x01, 0x04, 0x20)

        /** The curve named after the private value: P-256 ("prime256v1"), the only one Coinbase gives. */
        private val P256 = bytes("a00a06082a8648ce3d030107")

        private val random = SecureRandom()

        /** True when the key may only view: of all Coinbase says it "can", nothing else (trade, transfer, withdraw). */
        fun readOnly(permissions: JSONObject) = permissions.optBoolean("can_view") &&
            permissions.keys().asSequence().filter { it.startsWith("can_") && it != "can_view" }
                .none { permissions.optBoolean(it) }

        /**
         * The key in [secret] as Coinbase gives it: an Ed25519 key (base64 of 64 bytes, or of its first 32) or an ECDSA
         * one ("-----BEGIN EC PRIVATE KEY-----" and the lines after), also when pasted with its lines run together,
         * split by spaces, or with "\n" written out.
         */
        fun signingKey(secret: String): CoinbaseKey {
            val text = secret.replace("\\n", "\n")
            val ecdsa = PEM.find(text)?.groupValues?.get(1)?.let { decode(it.filter { c -> !c.isWhitespace() }) }
                ?.let(::p256Value)?.let(::p256Key)
            val seed = ed25519Seed(text)
            return when {
                ecdsa != null -> CoinbaseKey("ES256") { raw(ecdsaSignature(ecdsa, it)) }
                seed != null -> CoinbaseKey("EdDSA") { Ed25519.sign(seed, it) }
                else -> throw ExchangeException(UserTexts.get(R.string.exchange_coinbase_key_format))
            }
        }

        /**
         * The 32-byte private value of a SEC1 key on P-256, or null for anything else. Such a key, with its curve and
         * public point, takes 121 bytes: its length always fits the byte after the SEQUENCE tag.
         */
        private fun p256Value(der: ByteArray): ByteArray? {
            val head = 2 + SEC1_START.size
            val sec1 = der.size >= head + PART && der[0] == SEQUENCE &&
                der.copyOfRange(2, head).contentEquals(SEC1_START)
            val curve = if (sec1) der.copyOfRange(head + PART, minOf(der.size, head + PART + P256.size)) else null
            return if (curve != null && curve.contentEquals(P256)) der.copyOfRange(head, head + PART) else null
        }

        /**
         * The private part (32 bytes) of an Ed25519 key: base64 of it alone, or of it and its public key, which must
         * then be the one it makes (so that a key cut or mistyped is refused here, not by Coinbase).
         */
        private fun ed25519Seed(text: String): ByteArray? {
            val raw = decode(text.filter { !it.isWhitespace() }) ?: return null
            val seed = raw.copyOfRange(0, minOf(PART, raw.size))
            val whole = raw.size == 2 * PART && Ed25519.publicKey(seed).contentEquals(raw.copyOfRange(PART, raw.size))
            return if (raw.size == PART || whole) seed else null
        }

        /** A CDP token for one request to [uri] ("GET host/path"), good from [now] for two minutes. */
        fun token(name: String, key: CoinbaseKey, uri: String, now: Long, nonce: String): String {
            val header = JSONObject().put("alg", key.algorithm).put("kid", name).put("nonce", nonce).put("typ", "JWT")
            val claims = JSONObject().put("sub", name).put("iss", "cdp").put("nbf", now)
                .put("exp", now + TOKEN_SECONDS).put("uri", uri)
            val signedPart = url(header.toString().toByteArray(StandardCharsets.UTF_8)) + "." +
                url(claims.toString().toByteArray(StandardCharsets.UTF_8))
            return signedPart + "." + url(key.sign(signedPart.toByteArray(StandardCharsets.US_ASCII)))
        }

        /**
         * An ECDSA signature as Android gives it (DER, a SEQUENCE of r and s) as a JWT carries it: r and s, 32 bytes
         * each.
         */
        fun raw(der: ByteArray): ByteArray {
            val out = ByteArray(2 * PART)
            var at = 2
            for (part in 0..1) {
                val length = der[at + 1].toInt()
                val value = der.copyOfRange(at + 2, at + 2 + length)
                val n = minOf(PART, value.size)
                value.copyInto(out, part * PART + PART - n, value.size - n)
                at += 2 + length
            }
            return out
        }

        private fun nonce() =
            ByteArray(NONCE_BYTES).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    }
}

/** A Coinbase key ready to sign tokens: the JWT name of its algorithm, and how it signs. */
internal class CoinbaseKey(val algorithm: String, val sign: (ByteArray) -> ByteArray)

/** The DER signature (SHA-256 with ECDSA) of [data] with [key]. */
private fun ecdsaSignature(key: PrivateKey, data: ByteArray): ByteArray {
    val signer = Signature.getInstance("SHA256withECDSA")
    signer.initSign(key)
    signer.update(data)
    return signer.sign()
}

/** A P-256 private key made of its private [value] (32 bytes), or null when this phone cannot make one. */
private fun p256Key(value: ByteArray): PrivateKey? = try {
    KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(PKCS8_START + value))
} catch (ignored: GeneralSecurityException) {
    null
}

private fun decode(base64: String): ByteArray? = try {
    if (base64.isEmpty()) null else Base64.getDecoder().decode(base64)
} catch (ignored: IllegalArgumentException) {
    null
}

private fun url(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(HEX).toByte() }
