package com.coinfolio.portfolio.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.domain.ExchangeBalance
import com.coinfolio.portfolio.domain.UserTexts
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Read-only exchange connections (Binance, OKX, Bybit, Coinbase, Kraken).
 *
 * The API keys never leave this phone: they are encrypted with a key held by the Android
 * Keystore, are not synced to the cloud and are not part of any backup. A key that allows
 * trading, transfers or withdrawals is refused before it is saved. Requests go straight from
 * the phone to the exchange. Call network methods on a worker thread.
 */
object Exchanges {
    const val BINANCE = "binance"
    const val OKX = "okx"
    const val BYBIT = "bybit"
    const val COINBASE = "coinbase"
    const val KRAKEN = "kraken"

    @JvmField val ALL = arrayOf(BINANCE, OKX, BYBIT, COINBASE, KRAKEN)

    @JvmStatic fun title(id: String) = when (id) {
        OKX -> "OKX"
        BYBIT -> "Bybit"
        COINBASE -> "Coinbase"
        KRAKEN -> "Kraken"
        else -> "Binance"
    }

    class Credentials(val key: String, val secret: String, val passphrase: String = "")

    /** A problem the user can act on; [message] is an interface text, [code] the exchange's own code of it, if any. */
    open class ExchangeException(message: String, val code: String = "") : IOException(message)

    /** The key may do more than read: it is not used. */
    class KeyNotReadOnly(message: String) : ExchangeException(message)

    class Balance(val asset: String, val quantity: Double, val price: Double?) {
        val value: Double? get() = price?.let { it * quantity }
    }

    /** [balances] are all the coins held, those in earn products too; [earn] tells of the latter once more. */
    class Snapshot(
        val exchange: String,
        val at: Long,
        val balances: List<Balance>,
        val earn: List<EarnReading> = emptyList(),
    ) {
        /** Sum of the priced balances; [unpriced] lists assets without a USD price. */
        val total: Double get() = balances.sumOf { it.value ?: 0.0 }
        val unpriced: List<String> get() = balances.filter { it.price == null }.map { it.asset }
    }

    // ---- signatures (pure, unit-tested)

    @JvmStatic fun binanceSignature(query: String, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(query.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    @JvmStatic fun okxSignature(timestamp: String, method: String, path: String, body: String, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val signed = mac.doFinal((timestamp + method + path + body).toByteArray(StandardCharsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(signed)
    }

    /** Binance key permissions: only reading may be on. */
    @JvmStatic fun binanceReadOnly(restrictions: JSONObject): Boolean {
        if (!restrictions.optBoolean("enableReading")) return false
        // By what they are called, so a permission Binance adds one day is refused too until it is known to read.
        val granted = restrictions.keys().asSequence().filter { it.startsWith("enable") || it.startsWith("permits") }
        return granted.none { it !in BINANCE_READS && restrictions.optBoolean(it) }
    }

    /** Binance's permissions that only read, by its ordinary API and by the FIX one. */
    private val BINANCE_READS = setOf("enableReading", "enableFixReadOnly")

    /** OKX key permissions ("read_only", "trade", "withdraw"): only reading may be on. */
    @JvmStatic fun okxReadOnly(perm: String): Boolean {
        val parts = perm.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.all { it == "read_only" }
    }

    // ---- HTTP

    private const val TIMEOUT = 15_000
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** One request to an exchange, with what a POST sends, answered with its status and body (read up to MAX_BYTES). */
    fun interface Http {
        @Throws(IOException::class)
        fun send(url: String, method: String, headers: Map<String, String>, body: String): Reply
    }

    class Reply(val status: Int, val body: String)

    /** How the requests leave the phone; tests answer them themselves. */
    @VisibleForTesting
    @JvmStatic
    var http: Http = Http(::send)

    internal fun request(
        url: String,
        method: String,
        headers: Map<String, String>,
        exchange: String,
        body: String = "",
    ): String {
        ReadOnlyRequests.check(exchange, method, url, body)
        val reply = try {
            http.send(url, method, headers, body)
        } catch (e: SocketTimeoutException) {
            throw ExchangeException(UserTexts.get(R.string.exchange_timeout, title(exchange)))
        } catch (e: ExchangeException) {
            throw e
        } catch (e: IOException) {
            throw ExchangeException(UserTexts.get(R.string.exchange_no_connection, title(exchange)))
        }
        if (reply.status in 200..299) return reply.body
        throw explain(exchange, reply.status, reply.body)
    }

    private fun send(url: String, method: String, headers: Map<String, String>, sent: String): Reply {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = method
            // The key's headers go to the exchange alone, never on to where an answer points.
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT; connection.readTimeout = TIMEOUT
            connection.setRequestProperty("Accept", "application/json")
            for ((k, v) in headers) connection.setRequestProperty(k, v)
            if (method == "POST") {
                connection.doOutput = true
                connection.outputStream.use { it.write(sent.toByteArray(StandardCharsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                val out = ByteArrayOutputStream(); val buffer = ByteArray(16 * 1024); var total = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) {
                        val tooLarge = UserTexts.get(R.string.exchange_response_too_large)
                        throw ExchangeException(tooLarge)
                    }
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            } ?: ""
            return Reply(status, body)
        } finally {
            connection?.disconnect()
        }
    }

    /** Exchanges that answer a request from a region they do not serve with a bare HTTP 403. */
    private val BLOCKED_BY_403 = setOf(BINANCE, BYBIT)

    /** Bybit's codes for too many requests, and for a key it does not take (invalid, mis-signed, other IP, expired). */
    private val BYBIT_BUSY = setOf("10006", "10018")
    private val BYBIT_REFUSED = setOf("10003", "10004", "10007", "10010", "33004")

    /** Coinbase's answers to a token it cannot check, or of a key unknown or without "View": 401 and 403. */
    private val COINBASE_REFUSED = setOf(HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN)

    internal fun explain(exchange: String, status: Int, body: String): ExchangeException {
        val json = try { JSONObject(body) } catch (e: JSONException) { null }
        // Bybit names them "retCode" and "retMsg"; Coinbase says "message".
        val code = (json?.opt("code") ?: json?.opt("retCode"))?.toString() ?: ""
        val text = listOf("msg", "retMsg", "message").firstNotNullOfOrNull { json?.optString(it)?.ifEmpty { null } }
        return when {
            status == 451 || status == 403 && exchange in BLOCKED_BY_403 && code.isEmpty() ->
                ExchangeException(UserTexts.get(R.string.exchange_region, title(exchange)))
            status == 429 || status == 418 || code == "50011" || exchange == BYBIT && code in BYBIT_BUSY ->
                ExchangeException(UserTexts.get(R.string.exchange_rate_limited, title(exchange)))
            exchange == BINANCE && code == "-2015" || exchange == BINANCE && code == "-2014" ||
                exchange == OKX && code in setOf("50111", "50113", "50119") ||
                exchange == BYBIT && code in BYBIT_REFUSED ->
                ExchangeException(UserTexts.get(R.string.exchange_key_refused))
            exchange == COINBASE && status in COINBASE_REFUSED ->
                ExchangeException(UserTexts.get(R.string.exchange_coinbase_key_refused))
            exchange == OKX && code == "50105" ->
                ExchangeException(UserTexts.get(R.string.exchange_okx_passphrase))
            exchange == BINANCE && code == "-1021" || exchange == OKX && code == "50102" ||
                exchange == BYBIT && code == "10002" ->
                ExchangeException(UserTexts.get(R.string.exchange_clock))
            else -> ExchangeException(
                Texts.sentence((if (code.isEmpty()) {
                    UserTexts.get(R.string.exchange_http_error, title(exchange), status)
                } else {
                    UserTexts.get(R.string.exchange_http_error_code, title(exchange), status, code)
                }) + (text?.let { ": $it" } ?: "")),
                code,
            )
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** What the app asks of an exchange with a key: is it read-only, what is held, at what USD prices. */
    internal interface Client {
        /** Throws an ExchangeException the user can act on when the key is refused or allows more than reading. */
        fun verify()

        /** The ordinary balances: without what [earn] tells of, unless the exchange counts it among them itself. */
        fun balances(): Map<String, Double>
        fun prices(assets: Set<String>): Map<String, Double>

        /** The earn products that are read one by one; none where the balances hold them all. */
        fun earn(): List<EarnSource> = emptyList()

        /** The earn products that tell their rewards one by one; none where the exchange tells sums alone. */
        fun rewards(): List<RewardSource> = emptyList()
    }

    /** The client of [exchange] with [credentials]. */
    internal fun client(exchange: String, credentials: Credentials): Client =
        when (exchange) {
            OKX -> OkxClient(credentials)
            BYBIT -> BybitClient(credentials)
            COINBASE -> CoinbaseClient(credentials)
            KRAKEN -> KrakenClient(credentials)
            else -> BinanceClient(credentials)
        }

    /**
     * What [client] holds, priced where it can be, the largest value first and the unpriced last. An earn product that
     * does not answer is as [before] told.
     */
    internal fun load(exchange: String, client: Client, before: Snapshot? = null): Snapshot {
        val held = client.holdings(System.currentTimeMillis(), before?.earn.orEmpty())
        val prices = client.prices(held.balances.keys)
        val balances = held.balances.map { (asset, quantity) -> Balance(asset, quantity, prices[asset]) }
        return Snapshot(
            exchange, System.currentTimeMillis(), balances.sortedByDescending { it.value ?: -1.0 }, held.earn,
        )
    }

    /** Tickers counted as US dollars, at 1: dollars themselves and the coins pegged to them. */
    internal val STABLE = setOf("USDT", "USDC", "FDUSD", "TUSD", "DAI", "USD", "BUSD", "USDP", "PYUSD")

    /** Checks the key is valid and read-only, saves it encrypted, and loads balances. */
    @JvmStatic fun connect(c: Context, exchange: String, credentials: Credentials): Snapshot {
        val incomplete = credentials.key.isBlank() || credentials.secret.isBlank() ||
            exchange == OKX && credentials.passphrase.isBlank()
        if (incomplete)
            throw ExchangeException(UserTexts.get(R.string.exchange_fill_key))
        client(exchange, credentials).verify()
        ExchangeKeys.save(c, exchange, credentials)
        ExchangeKeyCheck(prefs(c)).passed(exchange)
        // Nothing of the last snapshot is kept: the new key may be of another account.
        return refresh(c, exchange, null)
    }

    @JvmStatic fun refresh(c: Context, exchange: String): Snapshot = refresh(c, exchange, last(c, exchange))

    private fun refresh(c: Context, exchange: String, before: Snapshot?): Snapshot {
        val credentials = ExchangeKeys.load(c, exchange)
            ?: throw ExchangeException(UserTexts.get(R.string.exchange_not_connected, title(exchange)))
        val client = client(exchange, credentials)
        ExchangeKeyCheck(prefs(c)).again(exchange, client)
        return load(exchange, client, before).also { keep(c, it) }
    }

    /** Keeps [snapshot] as what its exchange holds now, and in the exchange's history where it shows a change. */
    internal fun keep(c: Context, snapshot: Snapshot) {
        store(c, snapshot)
        ExchangeHistories.saw(c, snapshot)
    }

    @JvmStatic fun disconnect(c: Context, exchange: String) {
        ExchangeKeys.delete(c, exchange)
        prefs(c).edit().remove("snapshot/$exchange").remove("book/$exchange").remove("checked/$exchange").apply()
        ExchangeCorrections.forget(c, exchange)
        ExchangeHistories.forget(c, exchange)
    }

    /** Sign-out: another person signing in on this phone must not see these balances. */
    @JvmStatic fun clearAll(c: Context) { for (e in ALL) disconnect(c, e) }

    @JvmStatic fun connected(c: Context, exchange: String) = ExchangeKeys.has(c, exchange)

    // ---- the portfolio an exchange is counted in: kept on this phone, as its key is, under "book/<exchange>"
    //      ("" for the main portfolio, which the app names by no id; no entry while none is chosen)

    /**
     * Whether [exchange] has a portfolio to be counted in. One connected before exchanges were counted in portfolios
     * has none, until [adopt] gives it one.
     */
    @JvmStatic fun hasBook(c: Context, exchange: String): Boolean = prefs(c).contains("book/$exchange")

    /** The portfolio [exchange] is counted in: its id; null for the main one, and while it has none ([hasBook]). */
    @JvmStatic fun book(c: Context, exchange: String): String? =
        prefs(c).getString("book/$exchange", null)?.ifEmpty { null }

    /** Counts [exchange] in the portfolio [book] (null is the main one) from now on. */
    @JvmStatic fun setBook(c: Context, exchange: String, book: String?) {
        val same = hasBook(c, exchange) && book(c, exchange) == book
        prefs(c).edit().putString("book/$exchange", book ?: "").apply()
        if (!same) ExchangeChanges.changed()
    }

    /** Whether [exchange] is connected and counted in the portfolio [book] (null is the main one). */
    @JvmStatic fun countedIn(c: Context, exchange: String, book: String?): Boolean =
        connected(c, exchange) && hasBook(c, exchange) && book(c, exchange) == book

    /**
     * Gives each connected exchange that has no portfolio yet the portfolio [book] (null is the main one): an
     * exchange connected before exchanges were counted in portfolios is counted in the one open when the app first
     * asks. An exchange that has a portfolio keeps it.
     */
    @JvmStatic fun adopt(c: Context, book: String?) {
        for (exchange in ALL) if (connected(c, exchange) && !hasBook(c, exchange)) setBook(c, exchange, book)
    }

    /**
     * What the exchanges counted in the portfolio [book] (null is the main one) held when each was last read, one
     * exchange after another in the order of [ALL]: what the portfolio's list of assets adds to its records.
     */
    @JvmStatic fun heldIn(c: Context, book: String?): List<ExchangeBalance> = heldIn(c, book, HeldRecords.NONE)

    /**
     * [heldIn] where the portfolio's records hold [counted] of its exchanges: a balance those account for is marked
     * so ([ExchangeBalance.inRecords]), and the list of assets does not add it to them again.
     */
    @JvmStatic fun heldIn(c: Context, book: String?, counted: HeldRecords): List<ExchangeBalance> =
        ALL.filter { countedIn(c, it, book) }.flatMap { exchange ->
            last(c, exchange)?.balances.orEmpty().map {
                ExchangeBalance(exchange, it.asset, it.quantity, it.price, counted.covers(exchange, it.asset))
            }
        }

    /**
     * What the connected exchanges were worth when each was last read, in USD, by the portfolio each is counted in
     * (its id; null for the main one). Every exchange is in one portfolio, so a sum over the portfolios counts it
     * once; one that has no portfolio yet is left out until [adopt] gives it one.
     */
    @JvmStatic fun worthByBook(c: Context): Map<String?, Double> =
        ALL.filter { connected(c, it) && hasBook(c, it) }
            .groupBy({ book(c, it) }, { last(c, it)?.total ?: 0.0 })
            .mapValues { it.value.sum() }

    /**
     * The account's portfolios besides the main one are [books], and no other: an exchange counted in a portfolio
     * that is none of them (it was deleted) has no portfolio from now on, and the next [adopt] gives it one.
     */
    @JvmStatic fun keepBooks(c: Context, books: Collection<String>) {
        val gone = ALL.filter { exchange -> book(c, exchange).let { it != null && it !in books } }
        if (gone.isEmpty()) return
        val edit = prefs(c).edit()
        for (exchange in gone) edit.remove("book/$exchange")
        edit.apply()
        ExchangeChanges.changed()
    }

    // ---- last balances (amounts only, no keys), so the screen opens instantly

    private fun prefs(c: Context) =
        c.applicationContext.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)

    private fun store(c: Context, s: Snapshot) {
        val json = JSONObject().put("at", s.at).put("balances", JSONArray().apply {
            for (b in s.balances) {
                put(JSONObject().put("asset", b.asset).put("quantity", b.quantity)
                    .put("price", b.price ?: JSONObject.NULL))
            }
        }).put("earn", EarnJson.write(s.earn))
        prefs(c).edit().putString("snapshot/${s.exchange}", json.toString()).apply()
    }

    @JvmStatic fun last(c: Context, exchange: String): Snapshot? {
        val raw = prefs(c).getString("snapshot/$exchange", null) ?: return null
        return try {
            val json = JSONObject(raw); val a = json.getJSONArray("balances")
            Snapshot(exchange, json.getLong("at"), (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val price = if (o.isNull("price")) null else o.getDouble("price")
                Balance(o.getString("asset"), o.getDouble("quantity"), price)
            }, EarnJson.read(json.optJSONArray("earn")))
        } catch (e: JSONException) { null }
    }
}

/** A decimal sent as text; missing or unreadable counts as zero. */
internal fun JSONObject.number(name: String) = optString(name).toDoubleOrNull() ?: 0.0
