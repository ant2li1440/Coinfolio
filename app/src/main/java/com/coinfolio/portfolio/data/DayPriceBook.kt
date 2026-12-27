package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.Leg
import org.json.JSONException
import org.json.JSONObject

/**
 * The USD prices of past days that the records of exchanges needed and the app found: [prices] by what was priced
 * and its day ([key]), and, for what was asked and not found, when it was last asked ([asked], milliseconds), so
 * that a price no source has is not asked for at every turn.
 */
class DayPriceBook(
    val prices: Map<String, Double> = emptyMap(),
    val asked: Map<String, Long> = emptyMap(),
) : DayPrices {
    override fun usd(leg: Leg, date: String): Double? = key(leg, date)?.let(prices::get)

    /** Those of [needed] worth asking for at [now]: not found yet, and not asked for within [RETRY_MILLIS]. */
    fun wanted(needed: Set<Pair<Leg, String>>, now: Long): Set<Pair<Leg, String>> = needed.filterTo(LinkedHashSet()) {
        val key = key(it.first, it.second)
        val last = asked[key]
        key != null && key !in prices && (last == null || now - last >= RETRY_MILLIS || last > now)
    }

    /** The book after [asked] were asked for at [now] and [found] says which of them were found. */
    fun with(asked: Set<Pair<Leg, String>>, found: DayPrices, now: Long): DayPriceBook {
        val prices = HashMap(prices)
        val waiting = HashMap(this.asked)
        for ((leg, date) in asked) {
            val key = key(leg, date) ?: continue
            val price = found.usd(leg, date)?.takeIf(::told)
            if (price != null) prices[key] = price else waiting[key] = now
        }
        waiting.keys.removeAll(prices.keys)
        return DayPriceBook(prices, waiting)
    }

    /** The text the book is kept as, version 1: `{"version":1,"prices":{key:usd…},"asked":{key:millis…}}`. */
    fun encode(): String = JSONObject()
        .put("version", VERSION)
        .put("prices", JSONObject(prices.toSortedMap() as Map<*, *>))
        .put("asked", JSONObject(asked.toSortedMap() as Map<*, *>))
        .toString()

    companion object {
        private const val VERSION = 1

        /** A price that was not found is asked for again after six hours: a day's close comes when the day ends. */
        const val RETRY_MILLIS = 6 * 3_600_000L

        /**
         * What a price is kept under: `c:<coin id>@<day>` for a coin, `m:<code>@<day>` for a currency; null for
         * dollars, which need none.
         */
        fun key(leg: Leg, date: String): String? = when (leg) {
            is Leg.Coin -> "c:${leg.id}@$date"
            is Leg.Money -> "m:${leg.code}@$date"
            Leg.Usd -> null
        }

        /** The book kept as [text]; an empty one for a text this version did not write. */
        fun decode(text: String): DayPriceBook = try {
            val json = JSONObject(text)
            if (json.getInt("version") != VERSION) throw JSONException("Version ${json.get("version")}")
            val prices = json.getJSONObject("prices")
            val asked = json.getJSONObject("asked")
            DayPriceBook(
                prices.keys().asSequence().associateWith(prices::getDouble).filterValues(::told),
                asked.keys().asSequence().associateWith(asked::getLong),
            )
        } catch (ignored: JSONException) {
            DayPriceBook()
        }
    }
}
