package com.coinfolio.portfolio.data

import android.content.Context
import android.util.AtomicFile
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.Portfolio.BalanceOperation
import com.coinfolio.portfolio.domain.Portfolio.Purchase
import java.io.File
import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

/**
 * What the user says one of the app's estimates ([ExchangeLedger]) really was: the USD [price] of one coin, and, of
 * coins that came, the [date] they were bought (as the app stores a date; null leaves the estimate's own day).
 */
data class Correction(val price: Double, val date: String? = null) {
    /**
     * The [estimate] of coins that came, as this says it: the same coins under the same id, at this price, bought
     * no later than the estimate says they were there (an earlier day never takes a coin from a sale that needed
     * it; a later one could). Throws what the app's rules say of a purchase they refuse.
     */
    @Throws(IllegalArgumentException::class)
    fun of(estimate: Purchase): Purchase {
        val day = date?.takeIf { it <= estimate.date } ?: estimate.date
        return Purchase(estimate.id, estimate.coin, estimate.quantity, price, day, estimate.quantity * price)
            .also(Portfolio::validate)
    }

    /**
     * The [estimate] of coins that went, as this says it: the same sale at this price. Its day stays: an earlier
     * one could sell coins that were not there yet. Throws what the app's rules say of a sale they refuse.
     */
    @Throws(IllegalArgumentException::class)
    fun of(estimate: BalanceOperation): BalanceOperation {
        val coins = estimate.soldQuantity()
        return BalanceOperation.sale(estimate.id, estimate.coin, coins, price, coins * price, estimate.date,
            estimate.note).also(Portfolio::validate)
    }
}

/** What the app's estimate said before it was corrected: its day and the USD price of one coin. */
data class Estimate(val date: String, val price: Double)

/**
 * The corrections of the estimates among an exchange's records, kept in a file of the exchange beside its history,
 * on this phone only: no part of a portfolio's records, of the cloud or of a backup, and deleted with the exchange's
 * key, as the history that the estimates come from is. One that is missing, damaged or of another version reads as
 * no corrections: the estimates are the app's again.
 */
object ExchangeCorrections {
    /** Held while an exchange's corrections are read, changed and written back. */
    private val lock = Any()

    /** The file of [exchange], under a name that no exchange is called (their ids are plain words). */
    private fun file(c: Context, exchange: String): AtomicFile {
        val folder = File(c.applicationContext.filesDir, "exchange-history").apply { mkdirs() }
        return AtomicFile(File(folder, "corrections-$exchange.json"))
    }

    /** The corrections of [exchange]'s estimates, by the estimate's id. */
    @JvmStatic fun of(c: Context, exchange: String): Map<String, Correction> = synchronized(lock) { read(c, exchange) }

    /**
     * The estimate [id] of [exchange] is what [correction] says from now on. False when that could not be kept;
     * what was kept stays then.
     */
    @JvmStatic fun keep(c: Context, exchange: String, id: String, correction: Correction): Boolean =
        change(c, exchange) { it + (id to correction) }

    /** The estimate [id] of [exchange] is the app's own again. False when that could not be kept. */
    @JvmStatic fun drop(c: Context, exchange: String, id: String): Boolean = change(c, exchange) { it - id }

    /** Keeps nothing of [exchange] from now on. Tells no change: forgetting its history does. */
    internal fun forget(c: Context, exchange: String) {
        synchronized(lock) { file(c, exchange).delete() }
    }

    /** Writes back [exchange]'s corrections as [next] makes them, and says so, unless they are the same. */
    private fun change(
        c: Context,
        exchange: String,
        next: (Map<String, Correction>) -> Map<String, Correction>,
    ): Boolean {
        val kept = synchronized(lock) {
            val before = read(c, exchange)
            val after = next(before)
            if (after == before) return true
            write(c, exchange, after)
        }
        if (kept) ExchangeChanges.changed()
        return kept
    }

    private fun read(c: Context, exchange: String): Map<String, Correction> = try {
        val bytes = file(c, exchange).readFully()
        if (bytes.size > MAX_BYTES) emptyMap() else decode(String(bytes, Charsets.UTF_8))
    } catch (ignored: IOException) {
        emptyMap()
    }

    /** Keeps [corrections]; what was kept stays whole when writing fails, and false is the answer. */
    private fun write(c: Context, exchange: String, corrections: Map<String, Correction>): Boolean {
        val file = file(c, exchange)
        val stream = try {
            file.startWrite()
        } catch (ignored: IOException) {
            return false
        }
        return try {
            stream.write(encode(corrections).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
            true
        } catch (ignored: IOException) {
            file.failWrite(stream)
            false
        }
    }

    /** The text [corrections] are kept as, version 1: `{"version":1,"corrections":{id:{"price":usd,"date":day}…}}`. */
    fun encode(corrections: Map<String, Correction>): String {
        val all = JSONObject()
        for ((id, correction) in corrections) {
            all.put(id, JSONObject().put("price", correction.price).putOpt("date", correction.date))
        }
        return JSONObject().put("version", VERSION).put("corrections", all).toString()
    }

    /** The corrections kept as [text]; none for a text this version did not write. */
    fun decode(text: String): Map<String, Correction> = try {
        val json = JSONObject(text)
        if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
        val all = json.getJSONObject("corrections")
        val corrections = LinkedHashMap<String, Correction>()
        for (id in all.keys()) {
            val one = all.getJSONObject(id)
            corrections[id] = Correction(one.getDouble("price"), if (one.has("date")) one.getString("date") else null)
        }
        corrections
    } catch (ignored: JSONException) {
        emptyMap()
    }

    private const val VERSION = 1

    /** Some thousand corrections; a larger file is not one this store wrote. */
    private const val MAX_BYTES = 1024 * 1024
}
