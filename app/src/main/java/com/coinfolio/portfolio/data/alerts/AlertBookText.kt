package com.coinfolio.portfolio.data.alerts

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The text an [AlertBook] is kept as, version 1:
 * `{"version":1,"alerts":[{"id","kind","coin","threshold","currency","createdAt","peak","firedAt","symbol","held"}…]}`,
 * where `coin`, `peak`, `firedAt`, `symbol` and `held` (`{"coin id": quantity…}`) are left out when there are none.
 */
internal object AlertBookText {
    private const val VERSION = 1

    fun encode(alerts: List<PriceAlert>): String = JSONObject()
        .put("version", VERSION)
        .put("alerts", JSONArray(alerts.map { alert(it) }))
        .toString()

    /**
     * The alerts written as [text]; none for no text or for a text that cannot be read (only alerts are lost, which
     * the user can set again). An alert of a kind this version does not know is left out.
     */
    fun decode(text: String?): List<PriceAlert> = try {
        val json = JSONObject(text.orEmpty())
        if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
        val alerts = json.getJSONArray("alerts")
        (0 until alerts.length()).mapNotNull { alert(alerts.getJSONObject(it)) }
    } catch (ignored: JSONException) {
        emptyList()
    }

    private fun alert(a: PriceAlert): JSONObject {
        val json = JSONObject()
            .put("id", a.id)
            .put("kind", a.kind.name)
            .put("threshold", a.threshold)
            .put("currency", a.currency)
            .put("createdAt", a.createdAt)
        a.coin?.let { json.put("coin", it) }
        a.peak?.let { json.put("peak", it) }
        a.firedAt?.let { json.put("firedAt", it) }
        if (a.symbol.isNotEmpty()) json.put("symbol", a.symbol)
        a.held?.let { held -> json.put("held", JSONObject().also { h -> held.forEach { (id, n) -> h.put(id, n) } }) }
        return json
    }

    private fun alert(json: JSONObject): PriceAlert? {
        val kind = AlertKind.entries.firstOrNull { it.name == json.getString("kind") } ?: return null
        return PriceAlert(
            id = json.getString("id"),
            kind = kind,
            coin = if (json.has("coin")) json.getString("coin") else null,
            threshold = json.getDouble("threshold"),
            currency = json.getString("currency"),
            createdAt = json.getLong("createdAt"),
            peak = if (json.has("peak")) json.getDouble("peak") else null,
            firedAt = if (json.has("firedAt")) json.getLong("firedAt") else null,
            symbol = if (json.has("symbol")) json.getString("symbol") else "",
            held = json.optJSONObject("held")?.let { h -> h.keys().asSequence().associateWith { h.getDouble(it) } },
        )
    }
}
