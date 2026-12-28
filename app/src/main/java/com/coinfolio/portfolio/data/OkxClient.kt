package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.Exchanges.Credentials
import com.coinfolio.portfolio.data.Exchanges.KeyNotReadOnly
import com.coinfolio.portfolio.data.Exchanges.OKX
import com.coinfolio.portfolio.data.Exchanges.STABLE
import com.coinfolio.portfolio.data.Exchanges.explain
import com.coinfolio.portfolio.data.Exchanges.okxReadOnly
import com.coinfolio.portfolio.data.Exchanges.okxSignature
import com.coinfolio.portfolio.data.Exchanges.request
import com.coinfolio.portfolio.domain.UserTexts
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

private const val OKX_API = "https://www.okx.com"
private val OKX_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

/** OKX with a read-only key: trading, funding and savings balances, USD prices from USDT pairs. */
internal class OkxClient(private val c: Credentials) : Exchanges.Client {
    /** The data OKX answers a signed GET of [path] (its query in it) with. */
    internal fun signed(path: String): JSONArray {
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
            throw KeyNotReadOnly(UserTexts.get(R.string.exchange_okx_not_read_only))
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
        return out
    }

    override fun earn(): List<EarnSource> = listOf(
        EarnSource("savings") { signed("/api/v5/finance/savings/balance").rows().map(::savings) },
    )

    /** Coins lent out in Simple Earn. The "rate" among them is only the least the user would lend at, so no rate. */
    private fun savings(row: JSONObject): EarnPosition {
        val asset = row.optString("ccy")
        return EarnPosition(
            asset, row.number("amt"), EarnKind.FLEXIBLE, rewards = reward(asset, row.number("earnings")),
        )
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
