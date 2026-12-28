package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.data.Exchanges.Credentials
import com.coinfolio.portfolio.data.Exchanges.ExchangeException
import com.coinfolio.portfolio.data.Exchanges.KRAKEN
import com.coinfolio.portfolio.data.Exchanges.KeyNotReadOnly
import com.coinfolio.portfolio.data.Exchanges.STABLE
import com.coinfolio.portfolio.data.Exchanges.request
import com.coinfolio.portfolio.domain.UserTexts
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

private const val KRAKEN_API = "https://api.kraken.com"
private const val HTTP_OK = 200

/** What ends the name of a staked asset. */
private const val STAKED = ".S"

private const val NONCE_SCALE = 1000L

/** Kraken's answer to a key without the permission a request needs. */
private const val DENIED = "EGeneral:Permission denied"

/**
 * A limit buy of 0.0001 bitcoin at 1 US dollar, only checked ("validate"): Kraken never places it, and were it placed
 * it would be refused, costing less than Kraken's smallest order. Only a key that may trade gets past its permission.
 */
private val ORDER_CHECK = listOf(
    "ordertype" to "limit", "type" to "buy", "volume" to "0.0001", "pair" to "XBTUSD", "price" to "1",
    "validate" to "true",
)

/** The details of a withdrawal to an address name no account has: only a key that may withdraw gets that far. */
private val WITHDRAWAL_CHECK = listOf("asset" to "XBT", "key" to "coinfolio-read-only-check", "amount" to "0.0001")

/**
 * Kraken with a key that may only query funds: the spot balances (with those staked or earning), at USD prices of the
 * public pairs. [verify] reads the permissions Kraken names (GetApiKeyInfo), and asks for two things a read-only key
 * may not do, neither of which changes anything (see [ORDER_CHECK] and [WITHDRAWAL_CHECK]); each must be refused with
 * "EGeneral:Permission denied". Every answer comes with HTTP 200 and names what went wrong in "error".
 */
internal class KrakenClient(private val c: Credentials) : Exchanges.Client {
    /** Read before anything is sent: a secret that is not base64 is refused without a request. */
    private val secret = decodeSecret(c.secret)

    /** What Kraken's own names of its assets stand for, asked for once. */
    private val names: Map<String, String> by lazy(::assetNames)

    /** The whole answer to a private [method] with [params], signed with the key. */
    private fun post(method: String, params: List<Pair<String, String>>): JSONObject {
        val nonce = NONCE.updateAndGet { maxOf(it + 1, System.currentTimeMillis() * NONCE_SCALE) }.toString()
        val body = form(listOf("nonce" to nonce) + params)
        val path = "/0/private/$method"
        val headers = mapOf(
            "API-Key" to c.key, "API-Sign" to signature(path, nonce, body, secret),
            "Content-Type" to "application/x-www-form-urlencoded",
        )
        return JSONObject(request(KRAKEN_API + path, "POST", headers, KRAKEN, body))
    }

    /** True when Kraken lets the key do [method]: whatever it answers past its permission check. */
    private fun allowed(method: String, params: List<Pair<String, String>>): Boolean {
        val code = errors(post(method, params)).firstOrNull() ?: return true
        if (PAST_PERMISSION.none { code.startsWith(it) } && code != DENIED) throw refusal(code)
        return code != DENIED
    }

    override fun verify() {
        result(post("Balance", emptyList()))
        // What Kraken names tells also of a key that may deposit or lock coins in Earn. The two checks stay besides: a
        // name the app does not know, or no names at all, must not let a key that trades or withdraws through.
        val more = KrakenPermissions.more(post("GetApiKeyInfo", emptyList()))
        if (more || allowed("AddOrder", ORDER_CHECK) || allowed("WithdrawInfo", WITHDRAWAL_CHECK)) {
            throw KeyNotReadOnly(UserTexts.get(R.string.exchange_kraken_not_read_only))
        }
    }

    override fun balances(): Map<String, Double> {
        val held = result(post("Balance", emptyList()))
        val out = LinkedHashMap<String, Double>()
        for (code in held.keys()) {
            val amount = held.optString(code).toDoubleOrNull() ?: continue
            val asset = asset(code, names)
            if (amount > 0 && amount.isFinite()) out[asset] = (out[asset] ?: 0.0) + amount
        }
        return out
    }

    /** USD prices of the last trades of the public pairs: to USD, USDT or USDC, or through bitcoin. */
    override fun prices(assets: Set<String>): Map<String, Double> {
        val pairs = public("AssetPairs")
        val tickers = public("Ticker")
        val last = HashMap<Pair<String, String>, Double>()
        for (name in pairs.keys()) {
            val pair = pairs.optJSONObject(name) ?: continue
            val ticker = tickers.optJSONObject(name) ?: tickers.optJSONObject(pair.optString("altname"))
            val price = ticker?.optJSONArray("c")?.optString(0)?.toDoubleOrNull()
            if (price != null && price > 0 && price.isFinite()) {
                last[asset(pair.optString("base"), names) to asset(pair.optString("quote"), names)] = price
            }
        }
        return assets.mapNotNull { a -> price(a, last)?.let { a to it } }.toMap()
    }

    override fun earn(): List<EarnSource> =
        KrakenEarn({ method, params -> result(post(method, params)) }, { asset(it, names) }).sources()

    /** Kraken's own names of its assets ("XXBT" is "XBT", "ZUSD" is "USD"). */
    private fun assetNames(): Map<String, String> {
        val assets = public("Assets")
        return assets.keys().asSequence().associateWith { assets.optJSONObject(it)?.optString("altname") ?: it }
    }

    private fun public(method: String): JSONObject =
        result(JSONObject(request("$KRAKEN_API/0/public/$method", "GET", emptyMap(), KRAKEN)))

    companion object {
        /** Each nonce is larger than the one before, also between clients made in the same millisecond. */
        private val NONCE = AtomicLong()

        /** Quotes taken as US dollars, the best first. */
        private val QUOTES = listOf("USD", "USDT", "USDC")

        /** Kraken's errors from past its permission check: about the order or the withdrawal themselves. */
        private val PAST_PERMISSION = listOf("EOrder:", "EFunding:", "ETrade:", "EGeneral:Invalid arguments")

        private val BUSY = setOf("EAPI:Rate limit exceeded", "EGeneral:Too many requests", "EService:Throttled")
        private val REFUSED = setOf("EAPI:Invalid key", "EAPI:Invalid signature", DENIED)

        /** Kraken's tickers as everyone else writes them. */
        private val RENAMED = mapOf("XBT" to "BTC", "XDG" to "DOGE", "ETH2" to "ETH")

        /** The secret as bytes: Kraken gives it as base64. */
        fun decodeSecret(text: String): ByteArray {
            val bytes = try {
                Base64.getDecoder().decode(text.filter { !it.isWhitespace() })
            } catch (ignored: IllegalArgumentException) {
                null
            }
            return bytes?.takeIf { it.isNotEmpty() }
                ?: throw ExchangeException(UserTexts.get(R.string.exchange_kraken_key_format))
        }

        /** Base64 HMAC-SHA512 of [path] and the SHA-256 of [nonce] and [body], as Kraken signs a private request. */
        fun signature(path: String, nonce: String, body: String, secret: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest((nonce + body).toByteArray(StandardCharsets.UTF_8))
            val mac = Mac.getInstance("HmacSHA512")
            mac.init(SecretKeySpec(secret, "HmacSHA512"))
            return Base64.getEncoder().encodeToString(mac.doFinal(path.toByteArray(StandardCharsets.UTF_8) + digest))
        }

        /**
         * The coin a Kraken asset [code] holds: its own name without what follows a point (staked "DOT.S", earning
         * "USDC.M", "XBT.F"), with bitcoin, dogecoin and staked ether named as elsewhere. Of what is staked for a term,
         * the days of the term are no part of the name either ("DOT28.S", "SOL03.S").
         */
        fun asset(code: String, names: Map<String, String>): String {
            val point = code.substringBefore('.')
            val base = if (code.endsWith(STAKED)) point.trimEnd(Char::isDigit) else point
            val name = names[base] ?: base
            return RENAMED[name] ?: name
        }

        /** The USD price of [asset] from the [last] prices of pairs (base to quote), or null. */
        fun price(asset: String, last: Map<Pair<String, String>, Double>): Double? {
            val direct = QUOTES.firstNotNullOfOrNull { last[asset to it] }
            val viaBitcoin = last["BTC" to "USD"]?.let { usd ->
                last[asset to "BTC"]?.let { usd * it } ?: last["BTC" to asset]?.let { usd / it }
            }
            return if (asset in STABLE) 1.0 else direct ?: viaBitcoin
        }

        private fun errors(answer: JSONObject): List<String> {
            val list = answer.optJSONArray("error") ?: JSONArray()
            return (0 until list.length()).map { list.optString(it) }.filter { it.isNotEmpty() }
        }

        /** The "result" of an answer without errors; otherwise what the first error means for the user. */
        private fun result(answer: JSONObject): JSONObject {
            val code = errors(answer).firstOrNull()
            if (code != null) throw refusal(code)
            return answer.optJSONObject("result") ?: JSONObject()
        }

        /** What Kraken's error [code] means for the user. */
        fun refusal(code: String): ExchangeException = ExchangeException(
            when (code) {
                in REFUSED -> UserTexts.get(R.string.exchange_kraken_key_refused)
                in BUSY -> UserTexts.get(R.string.exchange_rate_limited, Exchanges.title(KRAKEN))
                "EAPI:Invalid nonce" -> UserTexts.get(R.string.exchange_kraken_nonce)
                else -> Texts.sentence(
                    UserTexts.get(R.string.exchange_http_error_code, Exchanges.title(KRAKEN), HTTP_OK, code),
                )
            },
            code,
        )

        private fun form(params: List<Pair<String, String>>) =
            params.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}

/** The permissions of a key as Kraken names them ("query-funds", "withdraw-funds", "modify-trades"). */
internal object KrakenPermissions {
    /** Words in the names of those that do more than read. */
    private val DOES =
        listOf("withdraw", "add", "deposit", "earn", "modify", "create", "close", "cancel", "transfer")

    /** Whether one of the permissions named in [answer] about the key does more than read; no when none is named. */
    fun more(answer: JSONObject): Boolean {
        val named = answer.optJSONObject("result")?.optJSONArray("permissions") ?: JSONArray()
        return (0 until named.length()).any { doesMore(named.optString(it)) }
    }

    /** Those that read begin with "query"; a name the app does not know is left to the two trials. */
    private fun doesMore(name: String): Boolean =
        !name.startsWith("query") && name.split('-', '_').any { word -> DOES.any { word.startsWith(it) } }
}
