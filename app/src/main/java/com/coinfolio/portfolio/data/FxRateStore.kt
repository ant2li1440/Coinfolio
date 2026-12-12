package com.coinfolio.portfolio.data

import android.util.AtomicFile
import com.coinfolio.portfolio.domain.Deal
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

/**
 * The daily rates of one display currency kept on the phone, so that amounts at the rates of their days open without
 * the network and only the new days are asked for. They are public data that can be fetched again: the file is no
 * part of any portfolio, account or backup, and one that is missing, damaged or of another version reads as no rates.
 */
class FxRateStore(directory: File, private val currency: String) {
    private val file: AtomicFile

    init {
        require(currency in Deal.CURRENCIES) { "not a deal currency: $currency" }
        file = AtomicFile(File(directory, "fx-daily-usd-" + currency.lowercase(Locale.ROOT)))
    }

    /** The kept rates; none when there is no readable file. */
    fun read(): FxDays = try {
        val bytes = file.readFully()
        if (bytes.size > MAX_BYTES) FxDays.none(currency) else parse(JSONObject(String(bytes, Charsets.UTF_8)))
    } catch (ignored: IOException) {
        FxDays.none(currency)
    } catch (ignored: JSONException) {
        FxDays.none(currency)
    } catch (ignored: DateTimeParseException) {
        FxDays.none(currency)
    }

    private fun parse(json: JSONObject): FxDays {
        val rates = json.getJSONObject("rates")
        val days = HashMap<LocalDate, Double>()
        for (day in rates.keys()) days[LocalDate.parse(day)] = rates.getDouble(day)
        val usable = json.getInt("version") == VERSION && json.getString("base") == "USD" &&
            json.getString("quote") == currency && days.values.all { it.isFinite() && it > 0 }
        return if (usable) FxDays(currency, days, json.getLong("checkedAt")) else FxDays.none(currency)
    }

    /** Keeps [days] in place of what was kept; the old file stays whole when writing fails. */
    fun write(days: FxDays) {
        require(days.currency == currency) { "rates of ${days.currency} in the file of $currency" }
        val rates = JSONObject()
        for ((day, rate) in days.rates) rates.put(day.toString(), rate)
        val bytes = JSONObject().put("version", VERSION).put("source", "frankfurter").put("base", "USD")
            .put("quote", currency).put("checkedAt", days.checkedAt).put("rates", rates)
            .toString().toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            throw failure
        }
    }

    private companion object {
        const val VERSION = 1

        /** Far above a century of days; a larger file is not one this store wrote. */
        const val MAX_BYTES = 4 * 1024 * 1024
    }
}
