package com.coinfolio.portfolio.data

import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The most fills OKX gives at once. */
private const val PAGE = 100

/** Requests in one reading: OKX allows 10 in 2 seconds. */
private const val PAGES = 3

private const val FILLS = "/api/v5/trade/fills-history?instType=SPOT&limit=$PAGE"

/**
 * OKX's spot fills of the last three months, which is as far back as it tells them (GET /api/v5/trade/fills-history).
 * OKX gives the newest first, 100 at most, and those older than a fill it is given ("after" with the fill's bill
 * number); so a reading starts from the newest and goes back until it meets a fill read before, or the end.
 *
 * Not read: fills older than three months, and what is not a spot fill (Convert, buying by card, Earn).
 *
 * The cursor: {"last": the newest bill number of the readings that reached their end; and, while a reading is
 * on its way back, "after": the oldest bill number it has come to, "top": the newest it began with}.
 */
internal class OkxTrades(private val api: OkxClient) : TradeSource {
    override fun trades(cursor: String, held: Set<String>): TradePage {
        val state = try {
            JSONObject(cursor.ifEmpty { "{}" })
        } catch (ignored: JSONException) {
            JSONObject()
        }
        val last = state.optString("last").toBigIntegerOrNull()
        var after = state.optString("after").toBigIntegerOrNull()
        var top = state.optString("top").toBigIntegerOrNull()
        val found = ArrayList<ExchangeTrade>()
        var asked = 0
        var done = false
        while (!done && asked < PAGES) {
            val rows = api.signed(FILLS + (after?.let { "&after=$it" } ?: ""))
            asked++
            val bills = bills(rows, last, found)
            val oldest = bills.minOrNull()
            top = listOfNotNull(top, bills.maxOrNull()).maxOrNull()
            done = rows.length() < PAGE || ended(oldest, last, after)
            after = oldest ?: after
        }
        val out = JSONObject()
        (if (done) top ?: last else last)?.let { out.put("last", it.toString()) }
        if (!done) out.put("after", after.toString()).put("top", top.toString())
        return TradePage(found, out.toString(), !done)
    }

    /** The bill numbers of [rows]; the fills among them newer than [last] go to [found]. */
    private fun bills(rows: JSONArray, last: BigInteger?, found: MutableList<ExchangeTrade>): List<BigInteger> =
        (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            row.optString("billId").toBigIntegerOrNull()?.also { bill ->
                if (last == null || bill > last) trade(row)?.let(found::add)
            }
        }

    /**
     * The way back has reached its end with an answer whose oldest bill is [oldest]: nothing in it, a fill read
     * before ([last] and older), or no further back than was asked ([after]).
     */
    private fun ended(oldest: BigInteger?, last: BigInteger?, after: BigInteger?): Boolean {
        if (oldest == null) return true
        val met = last != null && oldest <= last
        val stuck = after != null && oldest >= after
        return met || stuck
    }

    private fun trade(row: JSONObject): ExchangeTrade? {
        val pair = row.optString("instId").split('-')
        val side = row.optString("side")
        val quantity = row.number("fillSz")
        val price = row.number("fillPx")
        val time = row.optString("fillTime").toLongOrNull() ?: row.optString("ts").toLongOrNull() ?: 0L
        val market = pair.size == 2 && pair.none(String::isEmpty)
        val sided = side == "buy" || side == "sell"
        val amounts = told(quantity) && told(price) && time > 0
        if (!(market && sided && amounts)) return null
        return ExchangeTrade(
            id = row.optString("billId"),
            time = time,
            base = pair[0],
            quote = pair[1],
            filled = TradeFill(side == "buy", quantity, price),
            // OKX tells a fee taken as a negative number, and a rebate given as a positive one.
            fee = (-row.number("fee")).takeIf(::told)?.let { TradeFee(it, row.optString("feeCcy")) },
        )
    }
}
