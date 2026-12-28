package com.coinfolio.portfolio.data

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val DAY = 24 * 60 * 60 * 1000L

/** Binance tells the transfers of less than ninety days at once. */
private const val WINDOW = 89 * DAY

/** Binance opened in July 2017: nothing was moved there before. */
private const val OPENED = 1_498_867_200_000L

/** What was moved this long before the last reading is asked about again: it may not have been over by then. */
private const val UNFINISHED = 7 * DAY

/** The most transfers Binance gives at once. */
private const val MOST = 1000

/** The states of a deposit that is in the account: over, and not to be withdrawn yet. */
private const val DEPOSITED = 1
private const val LOCKED = 6

/** The states of a deposit seen in the network and not in the account yet. */
private const val FOUND = 0
private const val UNCONFIRMED = 8

/** The states of a withdrawal: sent, and those on the way to it. */
private const val WITHDRAWN = 6
private const val ASKED = 0
private const val AWAITING_APPROVAL = 2
private const val PROCESSED = 4

/** «2024-03-05 10:11:12», in UTC. */
private val WRITTEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/**
 * Binance's deposits and withdrawals of coins (GET /sapi/v1/capital/deposit/hisrec and /withdraw/history), those that
 * are over. Binance tells them for less than ninety days at once, so the first reading goes back from now to the
 * exchange's opening, window by window, one in each reading; later ones ask about what is new.
 *
 * Not read: money (deposits of a currency by card or bank), and more than a thousand transfers within ninety days.
 *
 * The cursor: {"to": when the last whole reading began (milliseconds); and, while a reading is on its way back,
 * "top": when it began, "back": how far back it has come}.
 */
internal class BinanceTransfers(private val api: BinanceClient) : TransferSource {
    override fun transfers(cursor: String, now: Long): TransferPage {
        val state = try {
            JSONObject(cursor.ifEmpty { "{}" })
        } catch (ignored: JSONException) {
            JSONObject()
        }
        val until = if (state.has("to")) state.optLong("to") - UNFINISHED else OPENED
        val top = state.optLong("top", now)
        val end = state.optLong("back", now)
        val start = maxOf(end - WINDOW, until)
        val deposits = rows("/sapi/v1/capital/deposit/hisrec", start, end, "&includeSource=true")
        val withdrawals = rows("/sapi/v1/capital/withdraw/history", start, end)
        val done = start <= until
        val next = if (done) JSONObject() else JSONObject(state.toString()).put("top", top).put("back", start)
        if (done) next.put("to", top)
        return TransferPage(
            deposits.mapNotNull(::deposit) + withdrawals.mapNotNull(::withdrawal),
            next.toString(),
            !done,
            deposits.any { status(it) in setOf(FOUND, UNCONFIRMED) } ||
                withdrawals.any { status(it) in setOf(ASKED, AWAITING_APPROVAL, PROCESSED) },
        )
    }

    private fun status(row: JSONObject) = row.optInt("status", -1)

    private fun rows(path: String, start: Long, end: Long, more: String = ""): List<JSONObject> {
        val answer = JSONArray(api.get(path, "startTime=$start&endTime=$end&limit=$MOST$more"))
        return (0 until answer.length()).map(answer::getJSONObject)
    }

    private fun deposit(row: JSONObject): ExchangeTransfer? {
        // When it was found in the network: the coins are counted soon after, and unlocked much later.
        val time = row.optLong("insertTime").takeIf { it > 0 } ?: row.optLong("completeTime")
        val quantity = row.number("amount")
        if (status(row) !in setOf(DEPOSITED, LOCKED) || time <= 0 || !told(quantity)) return null
        val mark = TransferMark.of(row.optString("sourceAddress"), row.optString("txId"))
        return ExchangeTransfer("in:" + row.optString("id"), time, true, row.optString("coin"), quantity, mark)
    }

    private fun withdrawal(row: JSONObject): ExchangeTransfer? {
        val time = time(row.optString("applyTime"))
        val quantity = row.number("amount")
        if (status(row) != WITHDRAWN || time == null || !told(quantity)) return null
        val asset = row.optString("coin")
        val fee = row.number("transactionFee").takeIf(::told)?.let { TradeFee(it, asset) }
        val mark = TransferMark.of(row.optString("address"), row.optString("txId"))
        return ExchangeTransfer("out:" + row.optString("id"), time, false, asset, quantity, mark, fee)
    }

    private fun time(written: String): Long? = try {
        LocalDateTime.parse(written, WRITTEN).toInstant(ZoneOffset.UTC).toEpochMilli()
    } catch (ignored: DateTimeParseException) {
        null
    }
}
