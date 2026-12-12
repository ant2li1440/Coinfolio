package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.UserTexts
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.TreeMap
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Daily exchange rates of the US dollar from Frankfurter (api.frankfurter.dev), a free service without keys that
 * blends the rates published by central banks and other official sources and keeps them back to the last century:
 * for each day, how many units of a currency one dollar bought. They value purchases in the display currency on the
 * day they were made. Only the currency and the days are sent.
 */
object FrankfurterRates {
    private const val API = "https://api.frankfurter.dev/v2/rates"
    private const val USD = "USD"

    /** The address of the rates of [currency] (a code of Deal.CURRENCIES) for one dollar, [from] to [to] included. */
    @JvmStatic fun url(currency: String, from: LocalDate, to: LocalDate): String {
        require(currency in Deal.CURRENCIES) { "not a deal currency: $currency" }
        return "$API?from=$from&to=$to&base=$USD&quotes=$currency"
    }

    /**
     * Day → units of [currency] for one dollar in Frankfurter's answer [raw]. Rows of another pair, a day that cannot
     * be read and a rate that is not a finite positive number are left out; an answer that is not a list is an error.
     */
    @JvmStatic fun parse(raw: String, currency: String): Map<LocalDate, Double> {
        val rows = try {
            JSONArray(raw)
        } catch (invalid: JSONException) {
            throw IOException(UserTexts.get(R.string.fx_invalid_data), invalid)
        }
        val days = TreeMap<LocalDate, Double>()
        for (i in 0 until rows.length()) rate(rows.optJSONObject(i), currency)?.let { (day, rate) -> days[day] = rate }
        return days
    }

    /** The day and rate of [row] when it is a finite positive rate of [currency] for one dollar on a readable day. */
    private fun rate(row: JSONObject?, currency: String): Pair<LocalDate, Double>? {
        if (row == null || row.optString("base") != USD || row.optString("quote") != currency) return null
        val day = try {
            LocalDate.parse(row.optString("date"))
        } catch (ignored: DateTimeParseException) {
            null
        }
        val rate = row.optDouble("rate", Double.NaN)
        return if (day != null && rate.isFinite() && rate > 0) day to rate else null
    }

    /** The rates of [currency] for one dollar, [from] to [to] included, from the network. Blocks. */
    @JvmStatic fun daily(currency: String, from: LocalDate, to: LocalDate): Map<LocalDate, Double> =
        parse(ExchangePrices.get(url(currency, from, to)), currency)
}
