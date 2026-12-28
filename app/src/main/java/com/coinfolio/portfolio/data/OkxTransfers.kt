package com.coinfolio.portfolio.data

import org.json.JSONException
import org.json.JSONObject

/** The most transfers OKX gives at once. */
private const val PAGE = 100

/** A transfer that is over: the coins are in the account, or on their way to the address. */
private const val OVER = "2"

/** A deposit waiting to be confirmed (0), or credited and not over yet (1). */
private val COMING = setOf("0", "1")

/** A withdrawal that came to its end: sent (2), refused (-1) or taken back (-2). Any other is under way. */
private val ENDED = setOf(OVER, "-1", "-2")

/** What was moved this long before the last reading is asked about again: it may not have been over by then. */
private const val UNFINISHED = 7 * 24 * 60 * 60 * 1000L

private const val DEPOSITS = "/api/v5/asset/deposit-history"
private const val WITHDRAWALS = "/api/v5/asset/withdrawal-history"

/**
 * OKX's deposits and withdrawals of coins (GET /api/v5/asset/deposit-history and /withdrawal-history), those that are
 * over. OKX gives the newest first, 100 at most, and those earlier than a time it is given ("after"); so a reading
 * goes back from the newest, a page of each at once, until it meets what was read before, or the end.
 *
 * The cursor: {"to": when the last whole reading began (milliseconds); and, while a reading is on its way back,
 * "top": when it began, "in", "out": how far back each of the two has come, 0 for one that has reached its end}.
 */
internal class OkxTransfers(private val api: OkxClient) : TransferSource {
    override fun transfers(cursor: String, now: Long): TransferPage {
        val state = try {
            JSONObject(cursor.ifEmpty { "{}" })
        } catch (ignored: JSONException) {
            JSONObject()
        }
        val until = if (state.has("to")) state.optLong("to") - UNFINISHED else 0L
        val top = state.optLong("top", now)
        val incoming = page(DEPOSITS, state.optLong("in", now), until)
        val outgoing = page(WITHDRAWALS, state.optLong("out", now), until)
        val done = incoming.back == 0L && outgoing.back == 0L
        val next = if (done) JSONObject() else JSONObject(state.toString()).put("top", top)
        if (done) next.put("to", top) else next.put("in", incoming.back).put("out", outgoing.back)
        return TransferPage(
            incoming.rows.mapNotNull(::deposit) + outgoing.rows.mapNotNull(::withdrawal),
            next.toString(),
            !done,
            incoming.rows.any { it.optString("state") in COMING } ||
                outgoing.rows.any { it.optString("state") !in ENDED },
        )
    }

    /** The [rows] of an answer, and how far [back] the reading has come with them: 0 once it is at its end. */
    private class Rows(val rows: List<JSONObject>, val back: Long)

    /** What [path] tells of before [back], down to [until]; nothing for a reading at its end. */
    private fun page(path: String, back: Long, until: Long): Rows {
        if (back == 0L) return Rows(emptyList(), 0L)
        val answer = api.signed("$path?after=$back&limit=$PAGE")
        val rows = (0 until answer.length()).map(answer::getJSONObject)
        // The moment of the last one is asked about again: more may have been moved in it.
        val next = (rows.mapNotNull { it.optString("ts").toLongOrNull() }.minOrNull() ?: 0L) + 1
        return Rows(rows, if (rows.size < PAGE || next <= until || next >= back) 0L else next)
    }

    private fun deposit(row: JSONObject): ExchangeTransfer? {
        // What another account of OKX sent has the number of that account's withdrawal in place of a transaction.
        val tx = row.optString("txId").ifBlank { row.optString("fromWdId") }
        return transfer(row, "in:" + row.optString("depId"), true, TransferMark.of(null, tx))
    }

    private fun withdrawal(row: JSONObject): ExchangeTransfer? {
        val number = row.optString("wdId")
        val tx = row.optString("txId").ifBlank { number }
        return transfer(row, "out:$number", false, TransferMark.of(row.optString("to"), tx))
    }

    private fun transfer(row: JSONObject, id: String, incoming: Boolean, mark: TransferMark): ExchangeTransfer? {
        val time = row.optString("ts").toLongOrNull() ?: 0L
        val quantity = row.number("amt")
        if (row.optString("state") != OVER || time <= 0 || !told(quantity)) return null
        val asset = row.optString("ccy")
        val fee = row.number("fee").takeIf(::told)?.let { TradeFee(it, row.optString("feeCcy").ifBlank { asset }) }
        return ExchangeTransfer(id, time, incoming, asset, quantity, mark, fee)
    }
}
