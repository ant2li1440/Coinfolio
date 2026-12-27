package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.Exchanges.STABLE
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The most trades Binance gives at once. */
private const val LIMIT = 1000

/** Requests for trades in one reading: Binance counts each as 20 of the 6000 a minute it allows an address. */
private const val REQUESTS = 5

/** What a coin held is looked for as traded against. */
private val QUOTES = listOf("USDT", "USDC", "FDUSD", "BUSD", "TUSD", "BTC", "ETH", "BNB", "EUR")

/**
 * Binance's spot trades. Binance tells them one pair at a time (GET /api/v3/myTrades, the pair mandatory), from a
 * trade's number on, 1000 at most; so a round of readings goes through the pairs worth asking: each coin held
 * against each of [QUOTES], where Binance has such a pair, and every pair that had trades before. A pair is read
 * from its first trade the first time and from the one after the last read later.
 *
 * Not read: a coin sold out before its pair was ever read, pairs against other quotes, pairs Binance has removed,
 * and what is not a spot trade (Convert, P2P, buying by card, Earn).
 *
 * The cursor: {"next": {"BTC-USDT": number of the trade to read from}, "left": [pairs of this round not read yet]}.
 */
internal class BinanceTrades(private val api: BinanceClient) : TradeSource {
    override fun trades(cursor: String, held: Set<String>): TradePage {
        val next = HashMap<String, Long>()
        val left = ArrayList<String>()
        read(cursor, next, left)
        // Nothing left of the round before: another begins.
        if (left.isEmpty()) left += pairs(held, next.keys)
        val found = ArrayList<ExchangeTrade>()
        var asked = 0
        while (left.isNotEmpty() && asked < REQUESTS) {
            val pair = left.first()
            val from = next[pair] ?: 0L
            val symbol = pair.replace("-", "")
            val rows = JSONArray(api.get("/api/v3/myTrades", "symbol=$symbol&fromId=$from&limit=$LIMIT"))
            asked++
            var last = -1L
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                last = maxOf(last, row.optLong("id", -1L))
                trade(pair, row)?.let(found::add)
            }
            if (last >= from) next[pair] = last + 1
            // A full answer has more behind it, unless it did not move on.
            if (rows.length() < LIMIT || last < from) left.removeAt(0)
        }
        return TradePage(found, written(next, left), left.isNotEmpty())
    }

    /** The pairs of a round, in a set order: what is held against each quote, and what was traded before. */
    private fun pairs(held: Set<String>, traded: Set<String>): List<String> {
        val real = api.symbols()
        val wanted = sortedSetOf<String>()
        for (base in held) {
            if (base !in STABLE) QUOTES.mapTo(wanted) { "$base-$it" }
        }
        wanted += traded
        return wanted.filter { it.replace("-", "") in real }
    }

    private fun trade(pair: String, row: JSONObject): ExchangeTrade? {
        val quantity = row.number("qty")
        val price = row.number("price")
        val time = row.optLong("time")
        val numbered = row.has("id") && time > 0
        if (!numbered || !told(quantity) || !told(price)) return null
        return ExchangeTrade(
            id = "${pair.replace("-", "")}:${row.optLong("id")}",
            time = time,
            base = pair.substringBefore('-'),
            quote = pair.substringAfter('-'),
            filled = TradeFill(row.optBoolean("isBuyer"), quantity, price),
            fee = row.number("commission").takeIf(::told)?.let { TradeFee(it, row.optString("commissionAsset")) },
        )
    }

    private fun read(cursor: String, next: MutableMap<String, Long>, left: MutableList<String>) {
        val json = try {
            JSONObject(cursor.ifEmpty { "{}" })
        } catch (ignored: JSONException) {
            JSONObject()
        }
        json.optJSONObject("next")?.let { ids -> ids.keys().forEach { next[it] = ids.optLong(it) } }
        json.optJSONArray("left")?.let { pairs -> (0 until pairs.length()).mapTo(left) { pairs.optString(it) } }
    }

    private fun written(next: Map<String, Long>, left: List<String>): String =
        JSONObject().put("next", JSONObject(next.toSortedMap() as Map<*, *>)).put("left", JSONArray(left)).toString()
}
