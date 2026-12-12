package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.domain.Deal
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * The daily rates of a display currency, for amounts at the rates of their days: kept on the phone (FxRateStore) and
 * brought up to date from [source] (Frankfurter) at most every [REFRESH_MS], or sooner when the records reach further
 * back than the kept days. After a failed ask the source rests for [RETRY_MS]. Blocking and one call at a time: call
 * it off the main thread, from one worker.
 */
class FxHistory(
    private val directory: File,
    private val source: Source = Source(FrankfurterRates::daily),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Units of a currency for one dollar on each day from [from] to [to]; an error when they cannot be had. */
    fun interface Source {
        @Throws(IOException::class)
        fun daily(currency: String, from: LocalDate, to: LocalDate): Map<LocalDate, Double>
    }

    private val failedAt = ConcurrentHashMap<String, Long>()

    /** The rates of [currency] kept on the phone; none for a currency without daily rates (USD, BTC). */
    fun kept(currency: String): FxDays =
        if (currency in Deal.CURRENCIES) FxRateStore(directory, currency).read() else FxDays.none(currency)

    /**
     * The rates of [currency] for records from [first] to [today]: the kept ones when they are recent and reach back
     * far enough, otherwise with the missing days asked for and kept. When asking fails, or failed within [RETRY_MS],
     * the kept ones.
     */
    fun upToDate(currency: String, first: LocalDate, today: LocalDate): FxDays {
        val kept = kept(currency)
        if (currency !in Deal.CURRENCIES || fresh(kept, first) || resting(currency)) return kept
        val (from, to) = kept.toAsk(first, today)
        val days = try {
            kept.with(source.daily(currency, from, to), clock())
        } catch (ignored: IOException) {
            failedAt[currency] = clock()
            null
        }
        days?.let(::keep)
        return days ?: kept
    }

    /** Whether [kept] was asked for within [REFRESH_MS] and reaches back to [first]. */
    private fun fresh(kept: FxDays, first: LocalDate): Boolean = kept.rates.isNotEmpty() &&
        clock() - kept.checkedAt in 0 until REFRESH_MS && !first.isBefore(kept.rates.firstKey())

    /** Whether asking for [currency] failed within [RETRY_MS]. */
    private fun resting(currency: String): Boolean =
        failedAt[currency]?.let { clock() - it in 0 until RETRY_MS } == true

    /** Keeps [days] for next time; when the file cannot be written they are still used now and asked for again. */
    private fun keep(days: FxDays) {
        try {
            FxRateStore(directory, days.currency).write(days)
        } catch (ignored: IOException) {
            // Asked for again next time.
        }
    }

    companion object {
        /** Central banks publish once a day; six hours keeps a day's new rate within the day. */
        const val REFRESH_MS = 6 * 60 * 60 * 1000L

        /** After a failed ask: so that a source that is down is not asked at every price refresh. */
        const val RETRY_MS = 5 * 60 * 1000L
    }
}
