package com.coinfolio.portfolio.data

import android.util.AtomicFile
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * An [ExchangeHistory] kept on the phone in a file of its exchange, version 1:
 * `{"version":1,"cursor","more","caughtUp","seenAt","trades":[{"id","time","base","quote","buy","quantity","price"`,
 * and `"fee","feeAsset"` where a fee was taken`}…],"seen":[{"at","held":{asset:{"quantity"`, and `"price"` where
 * one was told`}…}}…]}`.
 *
 * The file is kept beside the exchange's key, on this phone only: it is no part of a portfolio's records, of the
 * cloud or of a backup, and is deleted with the key. One that is missing, damaged or of another version reads as an
 * empty history: the trades are read from the exchange again, and what it was seen to hold starts from now.
 */
class ExchangeHistoryStore(directory: File, exchange: String) {
    private val file = AtomicFile(File(directory.apply { mkdirs() }, exchange))

    /** The kept history; an empty one when there is no readable file. */
    fun read(): ExchangeHistory = try {
        val bytes = file.readFully()
        if (bytes.size > MAX_BYTES) ExchangeHistory() else decode(String(bytes, Charsets.UTF_8))
    } catch (ignored: IOException) {
        ExchangeHistory()
    }

    /** Keeps [history] in place of what was kept; the old file stays whole when writing fails. */
    @Throws(IOException::class)
    fun write(history: ExchangeHistory) {
        val bytes = encode(history).toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            throw failure
        }
    }

    /** Keeps nothing from now on. */
    fun delete() = file.delete()

    companion object {
        private const val VERSION = 1

        /** Some hundred thousand trades; a larger file is not one this store wrote. */
        private const val MAX_BYTES = 48 * 1024 * 1024

        /** The text [history] is kept as. */
        fun encode(history: ExchangeHistory): String = JSONObject()
            .put("version", VERSION)
            .put("cursor", history.reading.cursor)
            .put("more", history.reading.more)
            .put("caughtUp", history.reading.caughtUp)
            .put("seenAt", history.seenAt)
            .put("trades", JSONArray(history.trades.map(::trade)))
            .put("seen", JSONArray(history.sightings.map(::sighting)))
            .toString()

        /** The history kept as [text]; an empty one for a text this version did not write. */
        fun decode(text: String): ExchangeHistory = try {
            val json = JSONObject(text)
            if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
            ExchangeHistory(
                objects(json.getJSONArray("trades")).map(::trade),
                TradeReading(json.getString("cursor"), json.getBoolean("more"), json.getLong("caughtUp")),
                objects(json.getJSONArray("seen")).map(::sighting),
                json.getLong("seenAt"),
            )
        } catch (ignored: JSONException) {
            ExchangeHistory()
        }

        private fun objects(array: JSONArray) = (0 until array.length()).map(array::getJSONObject)

        private fun trade(t: ExchangeTrade): JSONObject {
            val json = JSONObject().put("id", t.id).put("time", t.time).put("base", t.base).put("quote", t.quote)
                .put("buy", t.filled.buy).put("quantity", t.filled.quantity).put("price", t.filled.price)
            t.fee?.let { json.put("fee", it.quantity).put("feeAsset", it.asset) }
            return json
        }

        private fun trade(json: JSONObject) = ExchangeTrade(
            id = json.getString("id"),
            time = json.getLong("time"),
            base = json.getString("base"),
            quote = json.getString("quote"),
            filled = TradeFill(json.getBoolean("buy"), json.getDouble("quantity"), json.getDouble("price")),
            fee = if (json.has("fee")) TradeFee(json.getDouble("fee"), json.getString("feeAsset")) else null,
        )

        private fun sighting(s: Sighting): JSONObject {
            val held = JSONObject()
            for ((asset, balance) in s.changed) {
                held.put(asset, JSONObject().put("quantity", balance.quantity).putOpt("price", balance.price))
            }
            return JSONObject().put("at", s.at).put("held", held)
        }

        private fun sighting(json: JSONObject): Sighting {
            val held = json.getJSONObject("held")
            val changed = LinkedHashMap<String, SeenBalance>()
            for (asset in held.keys()) {
                val balance = held.getJSONObject(asset)
                val price = if (balance.has("price")) balance.getDouble("price") else null
                changed[asset] = SeenBalance(balance.getDouble("quantity"), price)
            }
            return Sighting(json.getLong("at"), changed)
        }
    }
}
