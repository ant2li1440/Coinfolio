package com.coinfolio.portfolio

import androidx.lifecycle.LifecycleOwner
import com.coinfolio.portfolio.data.FxDays
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The daily rates of the display currency, so that the pages count each record at the rate of its day
 * (DisplayLedger): those kept on the phone, brought up to date from Frankfurter in the background ([history]). When
 * other rates come for the currency in use, [changed] runs on the main thread. They are for the pages only: what is
 * stored, backed up and exported stays in dollars.
 */
class DisplayRates @JvmOverloads constructor(
    private val history: () -> FxHistory,
    private val work: SerialWork,
    private val changed: Runnable,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The rates last had; of the currency in use only while it has not changed since. Set on the main thread. */
    @Volatile private var days: FxDays = FxDays.none(USD)

    /** Grows each time other rates are taken ([changed]), so that what was counted with the earlier is not kept. */
    @Volatile var revision = 0
        private set

    /** The display currency on [today]: its rate now and the rates of the past days known so far. */
    fun display(today: LocalDate): DisplayLedger.Display {
        val code = Formats.currency
        val known = days.takeIf { it.currency == code }
        return DisplayLedger.Display(code, Formats.rate(), today) { day -> known?.on(day) }
    }

    /**
     * Brings the rates of the display currency up to date for records from [first] to [today], in the background
     * while [owner] lives, unless those had are recent and reach back far enough. Without records ([first] null),
     * and in dollars or bitcoin, there is nothing to bring.
     */
    fun refresh(owner: LifecycleOwner, first: LocalDate?, today: LocalDate) {
        val code = Formats.currency
        if (first == null || code !in Deal.CURRENCIES || recent(code, first)) return
        work.submit(owner, { history().upToDate(code, first, today) }) { got -> take(got) }
    }

    /** Whether the rates had are of [code], asked for within FxHistory.REFRESH_MS and reach back to [first]. */
    private fun recent(code: String, first: LocalDate): Boolean {
        val had = days
        return had.currency == code && had.rates.isNotEmpty() &&
            clock() - had.checkedAt in 0 until FxHistory.REFRESH_MS && !first.isBefore(had.rates.firstKey())
    }

    /**
     * [got] in place of the rates had, when it is of the currency in use and has rates; the pages are counted again
     * ([changed]) only when its rates are not those had.
     */
    private fun take(got: FxDays) {
        val had = days
        if (got.currency != Formats.currency || got.rates.isEmpty()) return
        days = got
        if (got.currency != had.currency || got.rates != had.rates) {
            revision++
            changed.run()
        }
    }

    companion object {
        private const val USD = "USD"

        /** The first day of [purchases] and [operations]; null when there are none or no date can be read. */
        @JvmStatic
        fun firstDay(purchases: List<Portfolio.Purchase>, operations: List<Portfolio.BalanceOperation>): LocalDate? =
            (purchases.asSequence().map { it.date } + operations.asSequence().map { it.date })
                .mapNotNull(::day).minOrNull()

        private fun day(date: String): LocalDate? = try {
            LocalDate.parse(date)
        } catch (ignored: DateTimeParseException) {
            null
        }
    }
}
