package com.coinfolio.portfolio.data

import java.time.LocalDate
import java.util.Collections
import java.util.SortedMap
import java.util.TreeMap

/**
 * The daily rates of one [currency]: units of it for one dollar by day, and when they were last asked for ([checkedAt],
 * epoch milliseconds, 0 when never).
 */
class FxDays(val currency: String, rates: Map<LocalDate, Double>, val checkedAt: Long) {
    val rates: SortedMap<LocalDate, Double> = Collections.unmodifiableSortedMap(TreeMap(rates))

    /**
     * The rate of [day], or of the closest day before it within a week, as a day without a published rate keeps the
     * last one; null when there is none so close.
     */
    fun on(day: LocalDate): Double? {
        val known = rates.headMap(day.plusDays(1))
        val last = if (known.isEmpty()) null else known.lastKey()
        return if (last != null && !last.isBefore(day.minusDays(CARRY_DAYS))) known.getValue(last) else null
    }

    /** These days with [fresh] laid over them, asked for at [at]. */
    fun with(fresh: Map<LocalDate, Double>, at: Long): FxDays = FxDays(currency, rates + fresh, at)

    /**
     * The days to ask for, first and last, so that every day from [first] to [today] is known. The last week known is
     * asked for again: the rate of a recent day can still change while late sources publish theirs. A [first] day after
     * [today] counts as today.
     */
    fun toAsk(first: LocalDate, today: LocalDate): Pair<LocalDate, LocalDate> {
        val from = minOf(first, today)
        if (rates.isEmpty() || from < rates.firstKey()) return from to today
        return minOf(maxOf(from, rates.lastKey().minusDays(RECHECK_DAYS)), today) to today
    }

    companion object {
        /** How many days back a day without a rate may take the last one. */
        const val CARRY_DAYS = 7L

        /** How many of the last known days are asked for again. */
        const val RECHECK_DAYS = 7L

        /** No rates of [currency] yet. */
        @JvmStatic fun none(currency: String): FxDays = FxDays(currency, emptyMap(), 0)
    }
}
