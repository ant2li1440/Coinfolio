package com.coinfolio.portfolio.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.UserTexts
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Read-only exchange connections (Binance, OKX).
 *
 * The API keys never leave this phone: they are encrypted with a key held by the Android
 * Keystore, are not synced to the cloud and are not part of any backup. A key that allows
 * trading, transfers or withdrawals is refused before it is saved. Requests go straight from
 * the phone to the exchange. Call network methods on a worker thread.
 */
object Exchanges {
    const val BINANCE = "binance"
    const val OKX = "okx"

    @JvmField val ALL = arrayOf(BINANCE, OKX)

    @JvmStatic fun title(id: String) = if (id == OKX) "OKX" else "Binance"

    class Credentials(val key: String, val secret: String, val passphrase: String = "")

    /** A problem the user can act on; [message] is a Russian interface text. */
    class ExchangeException(message: String) : IOException(message)

    class Balance(val asset: String, val quantity: Double, val price: Double?) {
        val value: Double? get() = price?.let { it * quantity }
    }

    class Snapshot(val exchange: String, val at: Long, val balances: List<Balance>) {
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
        val forbidden = listOf(
            "enableWithdrawals", "enableSpotAndMarginTrading", "enableInternalTransfer", "enableMargin",
            "enableFutures", "permitsUniversalTransfer", "enableVanillaOptions", "enablePortfolioMarginTrading",
            "enableFixApiTrade",
        )
        return forbidden.none { restrictions.optBoolean(it) }
    }

    /** OKX key permissions ("read_only", "trade", "withdraw"): only reading may be on. */
    @JvmStatic fun okxReadOnly(perm: String): Boolean {
        val parts = perm.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.all { it == "read_only" }
    }

    // ---- HTTP

    private const val TIMEOUT = 15_000
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** One request to an exchange, answered with its status and body (read up to MAX_BYTES). */
    fun interface Http {
        @Throws(IOException::class)
        fun send(url: String, method: String, headers: Map<String, String>): Reply
    }

    class Reply(val status: Int, val body: String)

    /** How the requests leave the phone; tests answer them themselves. */
    @VisibleForTesting
    @JvmStatic
    var http: Http = Http(::send)

    private fun request(url: String, method: String, headers: Map<String, String>, exchange: String): String {
        val reply = try {
            http.send(url, method, headers)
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

    private fun send(url: String, method: String, headers: Map<String, String>): Reply {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT; connection.readTimeout = TIMEOUT
            connection.setRequestProperty("Accept", "application/json")
            for ((k, v) in headers) connection.setRequestProperty(k, v)
            if (method == "POST") { connection.doOutput = true; connection.outputStream.close() }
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

    private fun explain(exchange: String, status: Int, body: String): ExchangeException {
        val json = try { JSONObject(body) } catch (e: JSONException) { null }
        val code = json?.opt("code")?.toString() ?: ""
        val text = json?.optString("msg")?.ifEmpty { null }
        return when {
            status == 451 || status == 403 && exchange == BINANCE && code.isEmpty() ->
                ExchangeException(UserTexts.get(R.string.exchange_region, title(exchange)))
            status == 429 || status == 418 || code == "50011" ->
                ExchangeException(UserTexts.get(R.string.exchange_rate_limited, title(exchange)))
            exchange == BINANCE && code == "-2015" || exchange == BINANCE && code == "-2014" ||
                exchange == OKX && code in setOf("50111", "50113", "50119") ->
                ExchangeException(UserTexts.get(R.string.exchange_key_refused))
            exchange == OKX && code == "50105" ->
                ExchangeException(UserTexts.get(R.string.exchange_okx_passphrase))
            exchange == BINANCE && code == "-1021" || exchange == OKX && code == "50102" ->
                ExchangeException(UserTexts.get(R.string.exchange_clock))
            else -> ExchangeException(
                (if (code.isEmpty()) {
                    UserTexts.get(R.string.exchange_http_error, title(exchange), status)
                } else {
                    UserTexts.get(R.string.exchange_http_error_code, title(exchange), status, code)
                }) + (text?.let { ": $it" } ?: "") + ".",
            )
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** What the app asks of an exchange with a key: is it read-only, what is held, at what USD prices. */
    internal interface Client {
        /** Throws an ExchangeException the user can act on when the key is refused or allows more than reading. */
        fun verify()
        fun balances(): Map<String, Double>
        fun prices(assets: Set<String>): Map<String, Double>
    }

    /** The client of [exchange] with [credentials]. */
    internal fun client(exchange: String, credentials: Credentials): Client =
        if (exchange == OKX) Okx(credentials) else Binance(credentials)

    /** What [client] holds, priced where it can be, the largest value first and the unpriced last. */
    internal fun load(exchange: String, client: Client): Snapshot {
        val balances = client.balances()
        val prices = client.prices(balances.keys)
        return Snapshot(exchange, System.currentTimeMillis(),
            balances.map { (asset, quantity) -> Balance(asset, quantity, prices[asset]) }
                .sortedByDescending { it.value ?: -1.0 })
    }

    // ---- Binance

    private const val BINANCE_API = "https://api.binance.com"

    private class Binance(private val c: Credentials) : Client {
        private var offset = 0L

        private fun syncClock() {
            val time = request("$BINANCE_API/api/v3/time", "GET", emptyMap(), BINANCE)
            val server = JSONObject(time).optLong("serverTime")
            if (server > 0) offset = server - System.currentTimeMillis()
        }

        private fun signed(method: String, path: String, params: String = ""): String {
            val query = (if (params.isEmpty()) "" else "$params&") +
                "recvWindow=10000&timestamp=${System.currentTimeMillis() + offset}"
            val url = "$BINANCE_API$path?$query&signature=${binanceSignature(query, c.secret)}"
            return request(url, method, mapOf("X-MBX-APIKEY" to c.key), BINANCE)
        }

        override fun verify() {
            syncClock()
            val restrictions = JSONObject(signed("GET", "/sapi/v1/account/apiRestrictions"))
            if (!binanceReadOnly(restrictions)) {
                throw ExchangeException(UserTexts.get(R.string.exchange_binance_not_read_only))
            }
        }

        override fun balances(): Map<String, Double> {
            if (offset == 0L) syncClock()
            val out = LinkedHashMap<String, Double>()
            fun add(asset: String, amount: Double) {
                if (amount > 0 && amount.isFinite()) out[asset] = (out[asset] ?: 0.0) + amount
            }
            val account = JSONObject(signed("GET", "/api/v3/account", "omitZeroBalances=true"))
            val spot = account.optJSONArray("balances") ?: JSONArray()
            for (i in 0 until spot.length()) {
                val b = spot.getJSONObject(i)
                val asset = b.optString("asset")
                // "LD…" are flexible-earn receipts; the earn positions below count those coins.
                if (asset.isEmpty() || asset.startsWith("LD")) continue
                add(asset, b.number("free") + b.number("locked"))
            }
            val funding = JSONArray(signed("POST", "/sapi/v1/asset/get-funding-asset"))
            for (i in 0 until funding.length()) {
                val b = funding.getJSONObject(i)
                add(b.optString("asset"), listOf("free", "locked", "freeze").sumOf { b.number(it) })
            }
            // Simple Earn is optional: an account without it simply has no positions.
            try {
                val flexible = JSONObject(signed("GET", "/sapi/v1/simple-earn/flexible/position", "size=100"))
                    .optJSONArray("rows") ?: JSONArray()
                for (i in 0 until flexible.length()) {
                    flexible.getJSONObject(i).let { add(it.optString("asset"), it.number("totalAmount")) }
                }
                val locked = JSONObject(signed("GET", "/sapi/v1/simple-earn/locked/position", "size=100"))
                    .optJSONArray("rows") ?: JSONArray()
                for (i in 0 until locked.length()) {
                    locked.getJSONObject(i).let { add(it.optString("asset"), it.number("amount")) }
                }
            } catch (ignored: ExchangeException) {}
            return out
        }

        /** USD prices from public USDT pairs (stablecoins at 1). */
        override fun prices(assets: Set<String>): Map<String, Double> {
            val all = JSONArray(request("$BINANCE_API/api/v3/ticker/price", "GET", emptyMap(), BINANCE))
            val usdt = HashMap<String, Double>()
            for (i in 0 until all.length()) {
                val t = all.getJSONObject(i); val symbol = t.optString("symbol")
                if (symbol.endsWith("USDT")) {
                    t.optString("price").toDoubleOrNull()?.let { if (it > 0) usdt[symbol.removeSuffix("USDT")] = it }
                }
            }
            return assets.mapNotNull { a -> (if (a in STABLE) 1.0 else usdt[a])?.let { a to it } }.toMap()
        }
    }

    // ---- OKX

    private const val OKX_API = "https://www.okx.com"
    private val OKX_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    private class Okx(private val c: Credentials) : Client {
        private fun signed(path: String): JSONArray {
            val stamp = OKX_TIME.format(Instant.now())
            val body = request("$OKX_API$path", "GET", mapOf(
                "OK-ACCESS-KEY" to c.key, "OK-ACCESS-SIGN" to okxSignature(stamp, "GET", path, "", c.secret),
                "OK-ACCESS-TIMESTAMP" to stamp, "OK-ACCESS-PASSPHRASE" to c.passphrase), OKX)
            val json = JSONObject(body)
            val code = json.optString("code")
            if (code != "0") throw explain(OKX, 200, body)
            return json.optJSONArray("data") ?: JSONArray()
        }

        override fun verify() {
            val perm = signed("/api/v5/account/config").optJSONObject(0)?.optString("perm") ?: ""
            if (!okxReadOnly(perm)) {
                throw ExchangeException(UserTexts.get(R.string.exchange_okx_not_read_only))
            }
        }

        override fun balances(): Map<String, Double> {
            val out = LinkedHashMap<String, Double>()
            fun add(asset: String, amount: Double) {
                if (amount > 0 && amount.isFinite()) out[asset] = (out[asset] ?: 0.0) + amount
            }
            val trading = signed("/api/v5/account/balance").optJSONObject(0)?.optJSONArray("details") ?: JSONArray()
            for (i in 0 until trading.length()) {
                trading.getJSONObject(i).let { add(it.optString("ccy"), it.number("cashBal")) }
            }
            val funding = signed("/api/v5/asset/balances")
            for (i in 0 until funding.length()) {
                funding.getJSONObject(i).let { add(it.optString("ccy"), it.number("bal")) }
            }
            try {
                val savings = signed("/api/v5/finance/savings/balance")
                for (i in 0 until savings.length()) {
                    savings.getJSONObject(i).let { add(it.optString("ccy"), it.number("amt")) }
                }
            } catch (ignored: ExchangeException) {}
            return out
        }

        override fun prices(assets: Set<String>): Map<String, Double> {
            val json = JSONObject(request("$OKX_API/api/v5/market/tickers?instType=SPOT", "GET", emptyMap(), OKX))
            val data = json.optJSONArray("data") ?: JSONArray()
            val usdt = HashMap<String, Double>()
            for (i in 0 until data.length()) {
                val t = data.getJSONObject(i); val id = t.optString("instId")
                if (id.endsWith("-USDT")) {
                    t.optString("last").toDoubleOrNull()?.let { if (it > 0) usdt[id.removeSuffix("-USDT")] = it }
                }
            }
            return assets.mapNotNull { a -> (if (a in STABLE) 1.0 else usdt[a])?.let { a to it } }.toMap()
        }
    }

    /** Tickers counted as US dollars, at 1: dollars themselves and the coins pegged to them. */
    internal val STABLE = setOf("USDT", "USDC", "FDUSD", "TUSD", "DAI", "USD", "BUSD", "USDP", "PYUSD")

    private fun Double?.orZero() = this ?: 0.0

    /** A decimal sent as text; missing or unreadable counts as zero. */
    private fun JSONObject.number(name: String) = optString(name).toDoubleOrNull().orZero()

    /** Checks the key is valid and read-only, saves it encrypted, and loads balances. */
    @JvmStatic fun connect(c: Context, exchange: String, credentials: Credentials): Snapshot {
        val incomplete = credentials.key.isBlank() || credentials.secret.isBlank() ||
            exchange == OKX && credentials.passphrase.isBlank()
        if (incomplete)
            throw ExchangeException(UserTexts.get(R.string.exchange_fill_key))
        client(exchange, credentials).verify()
        ExchangeKeys.save(c, exchange, credentials)
        return refresh(c, exchange)
    }

    @JvmStatic fun refresh(c: Context, exchange: String): Snapshot {
        val credentials = ExchangeKeys.load(c, exchange)
            ?: throw ExchangeException(UserTexts.get(R.string.exchange_not_connected, title(exchange)))
        val snapshot = load(exchange, client(exchange, credentials))
        store(c, snapshot)
        return snapshot
    }

    @JvmStatic fun disconnect(c: Context, exchange: String) {
        ExchangeKeys.delete(c, exchange)
        prefs(c).edit().remove("snapshot/$exchange").apply()
    }

    /** Sign-out: another person signing in on this phone must not see these balances. */
    @JvmStatic fun clearAll(c: Context) { for (e in ALL) disconnect(c, e) }

    @JvmStatic fun connected(c: Context, exchange: String) = ExchangeKeys.has(c, exchange)

    // ---- last balances (amounts only, no keys), so the screen opens instantly

    private fun prefs(c: Context) =
        c.applicationContext.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)

    private fun store(c: Context, s: Snapshot) {
        val json = JSONObject().put("at", s.at).put("balances", JSONArray().apply {
            for (b in s.balances) {
                put(JSONObject().put("asset", b.asset).put("quantity", b.quantity)
                    .put("price", b.price ?: JSONObject.NULL))
            }
        })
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
            })
        } catch (e: JSONException) { null }
    }
}
