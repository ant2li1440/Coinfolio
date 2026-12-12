package com.coinfolio.portfolio.domain

import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The records as the display currency counts them: each purchase, sale and income at the rate of its own day, so that
 * what was put in and what came out are worth in that currency what they were worth on their days. The amounts stay in
 * the ledger's unit, dollars, but at today's rate (the display currency's amount over today's rate): every page shows
 * them with the one current rate as before, and Portfolio and PortfolioAnalytics count them unchanged. A purchase paid
 * in the display currency keeps the amount paid. Ids, coins, quantities and dates are never changed.
 */
class DisplayLedger private constructor(
    @JvmField val purchases: List<Portfolio.Purchase>,
    @JvmField val operations: List<Portfolio.BalanceOperation>,
    /** Records of a day before today that took today's rate, as the rate of their day is not known. */
    @JvmField val atTodaysRate: Int,
) {
    /** Units of the display currency for one dollar on a past day; null when not known. */
    fun interface DayRates {
        fun on(day: LocalDate): Double?
    }

    /**
     * The display currency [code] on [today]: [now] units of it for one dollar today, null when not known, and [days]
     * the same on a past day.
     */
    class Display(
        @JvmField val code: String,
        @JvmField val now: Double?,
        @JvmField val today: LocalDate,
        @JvmField val days: DayRates,
    )

    private class Counting(val currency: String, val now: Double, val today: LocalDate, val rates: DayRates) {
        var atTodaysRate = 0

        fun purchase(p: Portfolio.Purchase): Portfolio.Purchase {
            val deal = p.deal
            if (deal != null && deal.currency == currency) return purchase(p, deal.price / now, deal.amount / now)
            val factor = factor(p.date)
            return if (factor == 1.0) p else purchase(p, p.price * factor, p.invested * factor)
        }

        private fun purchase(p: Portfolio.Purchase, price: Double, invested: Double): Portfolio.Purchase =
            if (fits(price, invested)) Portfolio.Purchase(p.id, p.coin, p.quantity, price, p.date, invested)
            else p.also { atTodaysRate++ }

        fun operation(o: Portfolio.BalanceOperation): Portfolio.BalanceOperation {
            val factor = if (o.isPriced) factor(o.date) else 1.0
            return when {
                factor == 1.0 -> o
                fits(o.price * factor, o.proceeds * factor) -> Portfolio.BalanceOperation(
                    o.id, o.coin, o.type, o.quantity, o.date, o.note, o.price * factor, o.proceeds * factor,
                )
                else -> o.also { atTodaysRate++ }
            }
        }

        /**
         * Dollars at today's rate for one dollar of [date]: 1 from today on, for a date that cannot be read, and for a
         * past day whose rate is not known (that one is counted).
         */
        private fun factor(date: String): Double {
            val day = try {
                LocalDate.parse(date)
            } catch (ignored: DateTimeParseException) {
                null
            }
            if (day == null || !day.isBefore(today)) return 1.0
            val rate = rates.on(day)?.takeIf { it.isFinite() && it > 0 }
            if (rate == null) atTodaysRate++
            return (rate ?: now) / now
        }

        /** Whether amounts stay within the ledger's limits, so that the records are still counted. */
        private fun fits(price: Double, amount: Double): Boolean =
            price.isFinite() && price <= Portfolio.MAX_INPUT && amount.isFinite() && amount <= Portfolio.MAX_INVESTED
    }

    companion object {
        private const val USD = "USD"

        /**
         * [purchases] and [operations] counted in the [display] currency. In dollars, or without today's rate (the
         * pages then show dollars), the records are given back as they are.
         */
        @JvmStatic fun of(
            purchases: List<Portfolio.Purchase>,
            operations: List<Portfolio.BalanceOperation>,
            display: Display,
        ): DisplayLedger {
            val now = display.now?.takeIf { it.isFinite() && it > 0 }
            if (display.code == USD || now == null) return DisplayLedger(purchases, operations, 0)
            val counting = Counting(display.code, now, display.today, display.days)
            val shown = purchases.map(counting::purchase)
            return DisplayLedger(shown, operations.map(counting::operation), counting.atTodaysRate)
        }
    }
}
