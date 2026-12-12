package com.coinfolio.portfolio.data

import java.io.IOException
import java.time.LocalDate
import java.util.function.BiConsumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Finds the USD rate of a currency on a day ([DealRates.on]); blocks and may throw [IOException]. Tests use fakes. */
fun interface DealRateFinder {
    @Throws(IOException::class)
    fun on(currency: String, day: LocalDate): DealRates.Rate
}

/** The rate the purchase form fills in for a purchase in another currency, looked up off the main thread. */
class DealRateSearch(
    private val finder: DealRateFinder = DealRateFinder { currency, day -> DealRates.on(currency, day) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** USD for one unit of [currency] on [day]. */
    suspend fun rate(currency: String, day: LocalDate): DealRates.Rate = withContext(io) { finder.on(currency, day) }

    /**
     * [done] gets the rate and null, or null and the reason there is none, on [scope]'s thread; when [scope] is
     * cancelled first, it gets nothing.
     */
    fun rateIn(
        scope: CoroutineScope,
        currency: String,
        day: LocalDate,
        done: BiConsumer<DealRates.Rate?, String?>,
    ): Job = scope.launch {
        val rate = try {
            rate(currency, day)
        } catch (e: IOException) {
            done.accept(null, e.message)
            return@launch
        }
        done.accept(rate, null)
    }
}
