package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.*
import com.coinfolio.portfolio.domain.*

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal((timestamp + method + path + body).toByteArray(StandardCharsets.UTF_8)))
    }

    /** Binance key permissions: only reading may be on. */
    @JvmStatic fun binanceReadOnly(restrictions: JSONObject): Boolean {
        if (!restrictions.optBoolean("enableReading")) return false
        val forbidden = listOf("enableWithdrawals", "enableSpotAndMarginTrading", "enableInternalTransfer", "enableMargin",
            "enableFutures", "permitsUniversalTransfer", "enableVanillaOptions", "enablePortfolioMarginTrading", "enableFixApiTrade")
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

    private fun request(url: String, method: String, headers: Map<String, String>, exchange: String): String {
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
                while (true) { val n = input.read(buffer); if (n < 0) break; total += n
                    if (total > MAX_BYTES) throw ExchangeException(I18n.t("Ответ биржи слишком велик.", "The exchange response is too large.")); out.write(buffer, 0, n) }
                out.toString("UTF-8")
            } ?: ""
            if (status in 200..299) return body
            throw explain(exchange, status, body)
        } catch (e: SocketTimeoutException) {
            throw ExchangeException(I18n.t("${title(exchange)} не ответила вовремя. Проверьте интернет и повторите.", "${title(exchange)} did not respond in time. Check the internet connection and try again."))
        } catch (e: ExchangeException) {
            throw e
        } catch (e: IOException) {
            throw ExchangeException(I18n.t("Не удалось соединиться с ${title(exchange)}. Проверьте интернет и повторите.", "Could not connect to ${title(exchange)}. Check the internet connection and try again."))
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
                ExchangeException(I18n.t("${title(exchange)} недоступна из вашего региона или сети.", "${title(exchange)} is not available from your region or network."))
            status == 429 || status == 418 || code == "50011" ->
                ExchangeException(I18n.t("${title(exchange)} ограничила частоту запросов. Повторите через минуту.", "${title(exchange)} rate-limited the requests. Try again in a minute."))
            exchange == BINANCE && code == "-2015" || exchange == BINANCE && code == "-2014" || exchange == OKX && code in setOf("50111", "50113", "50119") ->
                ExchangeException(I18n.t("Ключ не принят. Проверьте API Key и Secret Key.", "The key was not accepted. Check the API Key and Secret Key."))
            exchange == OKX && code == "50105" -> ExchangeException(I18n.t("Неверная фраза-пароль (passphrase) ключа OKX.", "Wrong passphrase for the OKX key."))
            exchange == BINANCE && code == "-1021" || exchange == OKX && code == "50102" ->
                ExchangeException(I18n.t("Время на телефоне расходится с биржей. Включите автоматическое время и повторите.", "The phone clock differs from the exchange. Turn on automatic time and try again."))
            else -> ExchangeException(I18n.t("${title(exchange)} вернула ошибку", "${title(exchange)} returned an error") +
                " (HTTP $status${if (code.isNotEmpty()) ", " + I18n.t("код", "code") + " $code" else ""})" +
                (text?.let { ": $it" } ?: "") + ".")
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---- Binance

    private const val BINANCE_API = "https://api.binance.com"

    private class Binance(private val c: Credentials) {
        private var offset = 0L

        private fun syncClock() {
            val server = JSONObject(request("$BINANCE_API/api/v3/time", "GET", emptyMap(), BINANCE)).optLong("serverTime")
            if (server > 0) offset = server - System.currentTimeMillis()
        }

        private fun signed(method: String, path: String, params: String = ""): String {
            val query = (if (params.isEmpty()) "" else "$params&") + "recvWindow=10000&timestamp=${System.currentTimeMillis() + offset}"
            val url = "$BINANCE_API$path?$query&signature=${binanceSignature(query, c.secret)}"
            return request(url, method, mapOf("X-MBX-APIKEY" to c.key), BINANCE)
        }

        fun verify() {
            syncClock()
            val restrictions = JSONObject(signed("GET", "/sapi/v1/account/apiRestrictions"))
            if (!binanceReadOnly(restrictions)) throw ExchangeException(I18n.t("Ключ Binance разрешает не только чтение. Создайте ключ, где включено только «Включить чтение» (Enable Reading).",
                "This Binance key allows more than reading. Create a key with only “Enable Reading” turned on."))
        }

        fun balances(): Map<String, Double> {
            if (offset == 0L) syncClock()
            val out = LinkedHashMap<String, Double>()
            fun add(asset: String, amount: Double) { if (amount > 0 && amount.isFinite()) out[asset] = (out[asset] ?: 0.0) + amount }
            val spot = JSONObject(signed("GET", "/api/v3/account", "omitZeroBalances=true")).optJSONArray("balances") ?: JSONArray()
            for (i in 0 until spot.length()) {
                val b = spot.getJSONObject(i)
                val asset = b.optString("asset")
                // "LD…" are flexible-earn receipts; the earn positions below count those coins.
                if (asset.isEmpty() || asset.startsWith("LD")) continue
                add(asset, b.optString("free").toDoubleOrNull().orZero() + b.optString("locked").toDoubleOrNull().orZero())
            }
            val funding = JSONArray(signed("POST", "/sapi/v1/asset/get-funding-asset"))
            for (i in 0 until funding.length()) {
                val b = funding.getJSONObject(i)
                add(b.optString("asset"), listOf("free", "locked", "freeze").sumOf { b.optString(it).toDoubleOrNull().orZero() })
            }
            // Simple Earn is optional: an account without it simply has no positions.
            try {
                val flexible = JSONObject(signed("GET", "/sapi/v1/simple-earn/flexible/position", "size=100")).optJSONArray("rows") ?: JSONArray()
                for (i in 0 until flexible.length()) flexible.getJSONObject(i).let { add(it.optString("asset"), it.optString("totalAmount").toDoubleOrNull().orZero()) }
                val locked = JSONObject(signed("GET", "/sapi/v1/simple-earn/locked/position", "size=100")).optJSONArray("rows") ?: JSONArray()
                for (i in 0 until locked.length()) locked.getJSONObject(i).let { add(it.optString("asset"), it.optString("amount").toDoubleOrNull().orZero()) }
            } catch (ignored: ExchangeException) {}
            return out
        }

        /** USD prices from public USDT pairs (stablecoins at 1). */
        fun prices(assets: Set<String>): Map<String, Double> {
            val all = JSONArray(request("$BINANCE_API/api/v3/ticker/price", "GET", emptyMap(), BINANCE))
            val usdt = HashMap<String, Double>()
            for (i in 0 until all.length()) {
                val t = all.getJSONObject(i); val symbol = t.optString("symbol")
                if (symbol.endsWith("USDT")) t.optString("price").toDoubleOrNull()?.let { if (it > 0) usdt[symbol.removeSuffix("USDT")] = it }
            }
            return assets.mapNotNull { a -> (if (a in STABLE) 1.0 else usdt[a])?.let { a to it } }.toMap()
        }
    }

    // ---- OKX

    private const val OKX_API = "https://www.okx.com"
    private val OKX_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    private class Okx(private val c: Credentials) {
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

        fun verify() {
            val perm = signed("/api/v5/account/config").optJSONObject(0)?.optString("perm") ?: ""
            if (!okxReadOnly(perm)) throw ExchangeException(I18n.t("Ключ OKX разрешает не только чтение. Создайте ключ только с разрешением «Чтение» (Read).",
                "This OKX key allows more than reading. Create a key with only the “Read” permission."))
        }

        fun balances(): Map<String, Double> {
            val out = LinkedHashMap<String, Double>()
            fun add(asset: String, amount: Double) { if (amount > 0 && amount.isFinite()) out[asset] = (out[asset] ?: 0.0) + amount }
            val trading = signed("/api/v5/account/balance").optJSONObject(0)?.optJSONArray("details") ?: JSONArray()
            for (i in 0 until trading.length()) trading.getJSONObject(i).let { add(it.optString("ccy"), it.optString("cashBal").toDoubleOrNull().orZero()) }
            val funding = signed("/api/v5/asset/balances")
            for (i in 0 until funding.length()) funding.getJSONObject(i).let { add(it.optString("ccy"), it.optString("bal").toDoubleOrNull().orZero()) }
            try {
                val savings = signed("/api/v5/finance/savings/balance")
                for (i in 0 until savings.length()) savings.getJSONObject(i).let { add(it.optString("ccy"), it.optString("amt").toDoubleOrNull().orZero()) }
            } catch (ignored: ExchangeException) {}
            return out
        }

        fun prices(assets: Set<String>): Map<String, Double> {
            val json = JSONObject(request("$OKX_API/api/v5/market/tickers?instType=SPOT", "GET", emptyMap(), OKX))
            val data = json.optJSONArray("data") ?: JSONArray()
            val usdt = HashMap<String, Double>()
            for (i in 0 until data.length()) {
                val t = data.getJSONObject(i); val id = t.optString("instId")
                if (id.endsWith("-USDT")) t.optString("last").toDoubleOrNull()?.let { if (it > 0) usdt[id.removeSuffix("-USDT")] = it }
            }
            return assets.mapNotNull { a -> (if (a in STABLE) 1.0 else usdt[a])?.let { a to it } }.toMap()
        }
    }

    private val STABLE = setOf("USDT", "USDC", "FDUSD", "TUSD", "DAI", "USD", "BUSD", "USDP", "PYUSD")

    private fun Double?.orZero() = this ?: 0.0

    /** Checks the key is valid and read-only, saves it encrypted, and loads balances. */
    @JvmStatic fun connect(c: Context, exchange: String, credentials: Credentials): Snapshot {
        if (credentials.key.isBlank() || credentials.secret.isBlank() || exchange == OKX && credentials.passphrase.isBlank())
            throw ExchangeException(I18n.t("Заполните все поля ключа.", "Fill in every key field."))
        if (exchange == OKX) Okx(credentials).verify() else Binance(credentials).verify()
        ExchangeKeys.save(c, exchange, credentials)
        return refresh(c, exchange)
    }

    @JvmStatic fun refresh(c: Context, exchange: String): Snapshot {
        val credentials = ExchangeKeys.load(c, exchange) ?: throw ExchangeException(I18n.t("${title(exchange)} не подключена.", "${title(exchange)} is not connected."))
        val balances: Map<String, Double>
        val prices: Map<String, Double>
        if (exchange == OKX) { val okx = Okx(credentials); balances = okx.balances(); prices = okx.prices(balances.keys) }
        else { val binance = Binance(credentials); balances = binance.balances(); prices = binance.prices(balances.keys) }
        val snapshot = Snapshot(exchange, System.currentTimeMillis(),
            balances.map { (asset, quantity) -> Balance(asset, quantity, prices[asset]) }
                .sortedByDescending { it.value ?: -1.0 })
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

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("coinfolio_exchanges_v1", Context.MODE_PRIVATE)

    private fun store(c: Context, s: Snapshot) {
        val json = JSONObject().put("at", s.at).put("balances", JSONArray().apply {
            for (b in s.balances) put(JSONObject().put("asset", b.asset).put("quantity", b.quantity).put("price", b.price ?: JSONObject.NULL))
        })
        prefs(c).edit().putString("snapshot/${s.exchange}", json.toString()).apply()
    }

    @JvmStatic fun last(c: Context, exchange: String): Snapshot? {
        val raw = prefs(c).getString("snapshot/$exchange", null) ?: return null
        return try {
            val json = JSONObject(raw); val a = json.getJSONArray("balances")
            Snapshot(exchange, json.getLong("at"), (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Balance(o.getString("asset"), o.getDouble("quantity"), if (o.isNull("price")) null else o.getDouble("price"))
            })
        } catch (e: JSONException) { null }
    }
}

/** API keys encrypted with an AES-GCM key that never leaves the Android Keystore. */
object ExchangeKeys {
    private const val ALIAS = "coinfolio_exchange_keys"
    private const val PREFS = "coinfolio_exchange_keys_v1"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generator.generateKey()
    }

    @JvmStatic fun save(c: Context, exchange: String, credentials: Exchanges.Credentials) {
        val plain = JSONObject().put("key", credentials.key.trim()).put("secret", credentials.secret.trim())
            .put("passphrase", credentials.passphrase).toString().toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain)
        prefs(c).edit().putString(exchange, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    @JvmStatic fun load(c: Context, exchange: String): Exchanges.Credentials? {
        val raw = prefs(c).getString(exchange, null) ?: return null
        return try {
            val sealed = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
            val json = JSONObject(String(cipher.doFinal(sealed, 12, sealed.size - 12), StandardCharsets.UTF_8))
            Exchanges.Credentials(json.getString("key"), json.getString("secret"), json.optString("passphrase"))
        } catch (e: Exception) {
            // A key that can no longer be decrypted (e.g. after a device restore) is useless: forget it.
            delete(c, exchange); null
        }
    }

    @JvmStatic fun has(c: Context, exchange: String) = prefs(c).contains(exchange)
    @JvmStatic fun delete(c: Context, exchange: String) { prefs(c).edit().remove(exchange).apply() }
}

/**
 * Live prices from public exchange tickers (no keys) for coins CoinGecko did not price.
 * Only curated CoinGecko id → ticker pairs are used, so a shared ticker never borrows
 * another token's price. Prices are USDT pairs, close to USD.
 */
object ExchangePrices {
    @JvmStatic fun prices(ids: Collection<String>): Map<String, Double> {
        val bases = LinkedHashMap<String, String>()
        for (id in ids) BinanceHistoryClient.symbol(id)?.let { bases[id] = it.removeSuffix("USDT") }
        if (bases.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Double>()
        try {
            val all = JSONArray(get("https://data-api.binance.vision/api/v3/ticker/price"))
            val usdt = HashMap<String, Double>()
            for (i in 0 until all.length()) all.getJSONObject(i).let { t ->
                val s = t.optString("symbol"); if (s.endsWith("USDT")) t.optString("price").toDoubleOrNull()?.let { if (it > 0) usdt[s.removeSuffix("USDT")] = it }
            }
            for ((id, base) in bases) usdt[base]?.let { out[id] = it }
        } catch (ignored: Exception) {}
        if (out.size < bases.size) try {
            val data = JSONObject(get("https://www.okx.com/api/v5/market/tickers?instType=SPOT")).optJSONArray("data") ?: JSONArray()
            val usdt = HashMap<String, Double>()
            for (i in 0 until data.length()) data.getJSONObject(i).let { t ->
                val s = t.optString("instId"); if (s.endsWith("-USDT")) t.optString("last").toDoubleOrNull()?.let { if (it > 0) usdt[s.removeSuffix("-USDT")] = it }
            }
            for ((id, base) in bases) if (id !in out) usdt[base]?.let { out[id] = it }
        } catch (ignored: Exception) {}
        return out
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12_000; c.readTimeout = 12_000
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { input ->
                val out = ByteArrayOutputStream(); val buffer = ByteArray(16 * 1024); var total = 0
                while (true) { val n = input.read(buffer); if (n < 0) break; total += n; if (total > 6 * 1024 * 1024) throw IOException("too large"); out.write(buffer, 0, n) }
                out.toString("UTF-8")
            }
        } finally { c.disconnect() }
    }
}
