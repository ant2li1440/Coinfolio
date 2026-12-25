package com.coinfolio.portfolio.domain

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Прибыль по месяцам», worked by hand. Today is 5 April 2025, 12:00 UTC. Bitcoin closed every day of January at
 * $21 000, of February at $25 000, of March at $24 000 and of April so far at $28 000, and is $30 000 now.
 */
class MonthlyProfitGoldenTest {
    private val now = at("2025-04-05", 12)
    private val bitcoin = closes("2025-01" to 21_000.0, "2025-02" to 25_000.0, "2025-03" to 24_000.0) +
        closes("2025-04" to 28_000.0)
    private val live = mapOf("bitcoin" to 30_000.0)

    private fun at(day: String, hour: Int, minute: Int = 0) =
        LocalDate.parse(day).toEpochDay() * PerformanceSeries.DAY_MS + hour * PerformanceSeries.HOUR_MS +
            minute * MINUTE_MS

    /** A close for every day of each month ("2025-01"): that month's price. */
    private fun closes(vararg months: Pair<String, Double>): Map<String, Double> = months.flatMap { (month, price) ->
        val of = YearMonth.parse(month)
        (1..of.lengthOfMonth()).map { of.atDay(it).toString() to price }
    }.toMap()

    private fun buy(coin: String, quantity: Double, price: Double, date: String) =
        Portfolio.Purchase("p-$coin-$date", coin, quantity, price, date, quantity * price)

    private fun sell(coin: String, quantity: Double, price: Double, date: String) =
        Portfolio.BalanceOperation.sale("s-$coin-$date", coin, quantity, price, quantity * price, date, "")

    /** The months of the whole history of these records, with [daily] closes and [quotes] now. */
    private fun months(
        purchases: List<Portfolio.Purchase>,
        operations: List<Portfolio.BalanceOperation> = emptyList(),
        daily: Map<String, Map<String, Double>> = mapOf("bitcoin" to bitcoin),
        quotes: Map<String, Double> = live,
        at: Long = now,
    ): List<MonthProfit> {
        val series = PerformanceSeries.build(purchases, operations, daily, null, quotes, at, at, null)
        return MonthlyProfit.of(series.frame(PerformanceSeries.H_ALL))
    }

    /** The [months] are those [expected] ("2025-01" to what it added), in order and to the cent. */
    private fun assertMonths(months: List<MonthProfit>, vararg expected: Pair<String, Double>) {
        assertEquals(expected.map { it.first }, months.map { "%d-%02d".format(it.year, it.month) })
        expected.zip(months).forEach { (wanted, month) ->
            assertEquals(wanted.first, wanted.second, month.profit, CENT)
        }
    }

    /**
     * 1 BTC bought for $20 000 on 10 January ended January at $21 000: +$1 000. Another bought for $23 000 on
     * 10 February: the two ended February at $50 000 for $43 000 put in, a result of $7 000, so February added
     * $6 000 ($4 000 on the first, $2 000 on the second from its price to the close). One sold for $26 000 on
     * 15 March made $4 500 over the average cost of $21 500; the other ended March at $24 000: 24 000 − 21 500 +
     * 4 500 = $7 000, so March added nothing (the sale's $1 000 over February's close, the other's $1 000 under it).
     * Now, at $30 000, the result is $13 000: April has added $6 000 so far.
     */
    @Test fun aMonthAddsWhatTheResultGrewByInIt() {
        val months = months(TWO_BOUGHT, listOf(sell("bitcoin", 1.0, 26_000.0, "2025-03-15")))
        assertMonths(months, "2025-01" to 1_000.0, "2025-02" to 6_000.0, "2025-03" to 0.0, "2025-04" to 6_000.0)
        assertTrue("Every day had its price", months.none { it.approximate })
    }

    /** Summed, the months are the result the portfolio shows: its value now, less what was put in, plus the sales'. */
    @Test fun summedTheMonthsAreThePortfoliosResult() {
        val operations = listOf(sell("bitcoin", 1.0, 26_000.0, "2025-03-15"))
        val shown = PortfolioAnalytics.calculate(Portfolio.holdings(TWO_BOUGHT, operations), live, emptyMap())
        assertEquals(13_000.0, shown.totalProfit, CENT)
        assertEquals(shown.totalProfit, months(TWO_BOUGHT, operations).sumOf { it.profit }, CENT)
    }

    /** Money put in is not a result: a coin bought at the price its day closed at adds nothing that day. */
    @Test fun newMoneyAddsNothingByItself() {
        val months = months(listOf(ONE_BOUGHT, buy("bitcoin", 1.0, 25_000.0, "2025-02-10")))
        // February: only the first coin's 21 000 → 25 000. March: both lose 1 000. April: both gain 6 000.
        assertMonths(months, "2025-01" to 1_000.0, "2025-02" to 4_000.0, "2025-03" to -2_000.0, "2025-04" to 12_000.0)
    }

    /**
     * Everything sold for $26 000 on 5 February: February added the $5 000 the sale made over January's close, and
     * the months after it, with nothing held, added nothing; they are still listed.
     */
    @Test fun monthsWithNothingHeldAddNothing() {
        val months = months(listOf(ONE_BOUGHT), listOf(sell("bitcoin", 1.0, 26_000.0, "2025-02-05")))
        assertMonths(months, "2025-01" to 1_000.0, "2025-02" to 5_000.0, "2025-03" to 0.0, "2025-04" to 0.0)
    }

    /**
     * 10 SOL bought for $1 000 on 10 February have no price until March ($150 a day; $200 now). February ends
     * without them, so what they did by then is counted in March: both are approximate. January (before them) and
     * April (they had a price at both of its ends) are not.
     */
    @Test fun aCoinWithoutAPriceAtAMonthsEndMakesThatMonthAndTheNextApproximate() {
        val purchases = listOf(ONE_BOUGHT, buy("solana", 10.0, 100.0, "2025-02-10"))
        val daily = mapOf("bitcoin" to bitcoin, "solana" to closes("2025-03" to 150.0, "2025-04" to 190.0))
        val months = months(purchases, daily = daily, quotes = live + ("solana" to 200.0))
        // February: bitcoin's 4 000. March: bitcoin −1 000 and the 500 Solana had made by its end. April: 6 000 + 500.
        assertMonths(months, "2025-01" to 1_000.0, "2025-02" to 4_000.0, "2025-03" to -500.0, "2025-04" to 6_500.0)
        assertEquals(listOf(false, true, true, false), months.map { it.approximate })
    }

    /**
     * Bitcoin has no closes from February to March: the last January close is carried for a week, and from then to
     * the end of March the portfolio cannot be valued. February ends as January did, and March adds nothing: both
     * are approximate, as is April, which has all that the three months made ($30 000 now, after $21 000).
     */
    @Test fun daysWithoutAnyPriceLeaveTheirMonthsApproximate() {
        val daily = mapOf("bitcoin" to closes("2025-01" to 21_000.0, "2025-04" to 28_000.0))
        val months = months(listOf(ONE_BOUGHT), daily = daily)
        assertMonths(months, "2025-01" to 1_000.0, "2025-02" to 0.0, "2025-03" to 0.0, "2025-04" to 9_000.0)
        assertEquals(listOf(false, true, true, true), months.map { it.approximate })
    }

    /**
     * A month ends with the close of its last day: Bitcoin closed 31 January at $22 000 after $21 000 the day
     * before, so January added $2 000 and February the $3 000 from there to its own last close.
     */
    @Test fun aMonthEndsWithTheCloseOfItsLastDay() {
        val daily = mapOf("bitcoin" to bitcoin + ("2025-01-31" to 22_000.0))
        val months = months(listOf(ONE_BOUGHT), daily = daily)
        assertMonths(months, "2025-01" to 2_000.0, "2025-02" to 3_000.0, "2025-03" to -1_000.0, "2025-04" to 6_000.0)
    }

    /** Thirty minutes into 1 April (UTC) the price now is April's: March ended with its last close. */
    @Test fun theFirstMinutesOfAMonthAreThatMonths() {
        val months = months(listOf(ONE_BOUGHT), at = at("2025-04-01", 0, HALF_HOUR))
        assertMonths(months, "2025-01" to 1_000.0, "2025-02" to 4_000.0, "2025-03" to -1_000.0, "2025-04" to 6_000.0)
    }

    /** No history, a frame of hours, or the prices of a coin that is only watched have no months. */
    @Test fun withoutDaysThereAreNoMonths() {
        assertEquals(emptyList<MonthProfit>(), MonthlyProfit.of(null))
        assertEquals(emptyList<MonthProfit>(), months(emptyList()))
        val series = PerformanceSeries.build(
            listOf(ONE_BOUGHT), emptyList(), mapOf("bitcoin" to bitcoin), null, live, now, now, null,
        )
        assertEquals(emptyList<MonthProfit>(), MonthlyProfit.of(series.frame(PerformanceSeries.H_DAY)))
        val days = series.frame(PerformanceSeries.H_ALL)
        assertEquals(MONTHS, MonthlyProfit.of(days).size)
        val watched = PerformanceSeries.Frame(days.points, days.trades, days.start, days.end, false, true)
        assertEquals(emptyList<MonthProfit>(), MonthlyProfit.of(watched))
    }

    private companion object {
        const val CENT = 0.005
        const val MINUTE_MS = 60_000L
        const val HALF_HOUR = 30

        /** The months from the first purchase to today: January to April. */
        const val MONTHS = 4

        /** 1 BTC bought for $20 000 on 10 January, and with it another bought for $23 000 on 10 February. */
        val ONE_BOUGHT = Portfolio.Purchase("p1", "bitcoin", 1.0, 20_000.0, "2025-01-10", 20_000.0)
        val TWO_BOUGHT = listOf(ONE_BOUGHT, Portfolio.Purchase("p2", "bitcoin", 1.0, 23_000.0, "2025-02-10", 23_000.0))
    }
}
