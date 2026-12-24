package com.coinfolio.portfolio.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The value history counted in the display currency at the rates of its days, worked by hand in euros. Today is
 * 1 March 2025, 12:30 UTC, and a dollar is 0.96 euro; it was 0.97 on 26 February, 0.98 on 27 February and 0.94 on
 * 28 February. 1 BTC was bought for $90 000 on 26 February (€87 300) and half of it sold for $50 000 on 27 February
 * (€49 000). Bitcoin closed at $90 000, $100 000 and $80 000 on those days and is $95 000 now. Amounts come out in
 * dollars at today's rate, so the chart shows them times 0.96: that product is what is checked.
 */
class DisplaySeriesGoldenTest {
    private val today = LocalDate.parse("2025-03-01")
    private val now = today.toEpochDay() * PerformanceSeries.DAY_MS + 12 * PerformanceSeries.HOUR_MS + 30 * 60_000L
    private val rate = 0.96
    private val euros = DisplayLedger.DayRates { day ->
        mapOf("2025-02-26" to 0.97, "2025-02-27" to 0.98, "2025-02-28" to 0.94)[day.toString()]
    }
    private val purchases = listOf(Portfolio.Purchase("a", "bitcoin", 1.0, 90_000.0, "2025-02-26", 90_000.0))
    private val operations =
        listOf(Portfolio.BalanceOperation.sale("s", "bitcoin", 0.5, 100_000.0, 50_000.0, "2025-02-27", ""))
    private val daily = mapOf(
        "bitcoin" to mapOf("2025-02-26" to 90_000.0, "2025-02-27" to 100_000.0, "2025-02-28" to 80_000.0),
    )

    /** Bitcoin at $80 000 at every hourly close of the last 24 hours. */
    private val hourly = mapOf(
        "bitcoin" to (0L until 24L).associate { (now / PerformanceSeries.HOUR_MS - it) * 3_600L to 80_000.0 },
    )
    private val live = mapOf("bitcoin" to 95_000.0)

    private fun display(code: String, now: Double?, days: DisplayLedger.DayRates = euros) =
        DisplayLedger.Display(code, now, today, days)

    private fun series(display: DisplayLedger.Display, coin: String? = null) =
        DisplaySeries.build(purchases, operations, daily, hourly, live, now, now, coin, display)

    private fun inDollars(coin: String? = null) =
        PerformanceSeries.build(purchases, operations, daily, hourly, live, now, now, coin)

    /** The days of the all-time chart: 26, 27 and 28 February, then now. */
    private fun days(series: PerformanceSeries) = series.frame(PerformanceSeries.H_ALL).points

    private fun euros(amount: Double?) = amount!! * rate

    /**
     * 26 February: 1 BTC worth €87 300 (90 000 × 0.97), €87 300 put in. 27 February: 0.5 BTC worth €49 000
     * (0.5 × 100 000 × 0.98), €43 650 left in, €5 350 realised (49 000 − 43 650): result €10 700. 28 February:
     * €37 600 (0.5 × 80 000 × 0.94): result −€700. Now: €45 600 (0.5 × 95 000 × 0.96): result €7 300 (at today's rate
     * alone it would be €7 200).
     */
    @Test fun eachDayIsWorthWhatItWasWorthAtItsRate() {
        val days = days(series(display("EUR", rate)))
        assertEquals(4, days.size)
        val expected = listOf(
            listOf(87_300.0, 87_300.0, 0.0, 0.0),
            listOf(49_000.0, 43_650.0, 5_350.0, 10_700.0),
            listOf(37_600.0, 43_650.0, 5_350.0, -700.0),
            listOf(45_600.0, 43_650.0, 5_350.0, 7_300.0),
        )
        days.forEachIndexed { i, p ->
            val figures = listOf(euros(p.value), p.invested * rate, p.realized * rate, euros(p.profit()))
            expected[i].zip(figures).forEach { (want, got) -> assertEquals("day $i", want, got, 0.005) }
            assertEquals("day $i: all put in", 87_300.0, p.grossInvested * rate, 0.005)
        }
        assertEquals(7_300.0 / 87_300.0 * 100, days.last().roi()!!, 1e-9)
    }

    /** The purchase on the chart is €87 300 for 1 BTC, the price of its day in euros. */
    @Test fun aPurchaseOnTheChartIsAtItsDaysRate() {
        val trade = series(display("EUR", rate)).frame(PerformanceSeries.H_ALL).trades.single()
        assertEquals(87_300.0, trade.invested * rate, 0.005)
        assertEquals(87_300.0, trade.price * rate, 0.005)
        assertEquals(1.0, trade.quantity, 0.0)
    }

    /**
     * The coin's own chart: its price was €98 000 on 27 February (100 000 × 0.98) and €75 200 on 28 February
     * (80 000 × 0.94); the price paid, €87 300 a coin. Now €91 200 (95 000 × 0.96).
     */
    @Test fun theCoinsPriceIsAtTheRateOfEachDay() {
        val days = days(series(display("EUR", rate), "bitcoin"))
        assertEquals(listOf(87_300.0, 98_000.0, 75_200.0, 91_200.0), days.map { it.price!! * rate }.map(::cents))
        days.forEach { assertEquals(87_300.0, it.average!! * rate, 0.005) }
        assertEquals(43_650.0, days.last().cost!! * rate, 0.005)
    }

    /**
     * The last 24 hours keep today's rate: at $80 000 the half coin is €38 400 at every hour, the hours of 28 February
     * too (the close of that day, at its rate, is €37 600). What was put in stays at the rates of the records' days.
     */
    @Test fun theLast24HoursStayAtTodaysRate() {
        val hours = series(display("EUR", rate)).frame(PerformanceSeries.H_DAY).points
        val dollars = inDollars().frame(PerformanceSeries.H_DAY).points
        assertEquals(dollars.size, hours.size)
        hours.zip(dollars).dropLast(1).forEach { (shown, usd) ->
            assertEquals(38_400.0, euros(shown.value), 0.005)
            assertEquals(usd.value!!, shown.value!!, 0.0)
            assertEquals(43_650.0, shown.invested * rate, 0.005)
        }
        assertEquals("now, at the live quote", 45_600.0, euros(hours.last().value), 0.005)
    }

    /**
     * A coin the portfolio has no records of has its price alone (WatchSeries), a past day's at that day's rate as
     * above: €87 300, €98 000 and €75 200, and €91 200 now. The last 24 hours stay at today's rate, and in dollars
     * the closes are as they came.
     */
    @Test fun aCoinWithoutRecordsHasItsPriceAtTheRateOfEachDay() {
        val watched = DisplaySeries.watch(daily, hourly, live, now, now, "bitcoin", display("EUR", rate))
        val days = days(watched)
        assertEquals(listOf(87_300.0, 98_000.0, 75_200.0, 91_200.0), days.map { it.price!! * rate }.map(::cents))
        assertEquals(listOf(false, false, false, false), days.map { it.valued() })
        assertEquals(true, watched.frame(PerformanceSeries.H_ALL).prices)
        watched.frame(PerformanceSeries.H_DAY).points.dropLast(1).forEach { assertEquals(80_000.0, it.price!!, 0.0) }
        val dollars = DisplaySeries.watch(daily, hourly, live, now, now, "bitcoin", display("USD", 1.0))
        assertEquals(listOf(90_000.0, 100_000.0, 80_000.0, 95_000.0), days(dollars).map { it.price })
        // A coin nothing is known of has now alone, without a price.
        val unknown = days(DisplaySeries.watch(daily, hourly, live, now, now, "ethereum", display("EUR", rate)))
        assertEquals(listOf<Double?>(null), unknown.map { it.price })
        val nothing = days(DisplaySeries.watch(null, null, null, 0, now, "bitcoin", display("EUR", rate)))
        assertEquals(listOf<Double?>(null), nothing.map { it.price })
    }

    /** In dollars, and without today's rate, the chart is the one in dollars: the closes are not even copied. */
    @Test fun inDollarsOrWithoutTodaysRateTheChartIsInDollars() {
        assertSame(daily, DisplaySeries.closes(daily, display("USD", 1.0)))
        assertSame(daily, DisplaySeries.closes(daily, display("EUR", null)))
        assertSame(daily, DisplaySeries.closes(daily, display("EUR", Double.NaN)))
        assertSame(daily, DisplaySeries.closes(daily, display("EUR", Double.POSITIVE_INFINITY)))
        assertNull(DisplaySeries.closes(null, display("EUR", rate)))
        for (display in listOf(display("USD", 1.0), display("EUR", null))) {
            assertSamePoints(inDollars(), series(display))
            assertSamePoints(inDollars("bitcoin"), series(display, "bitcoin"))
        }
    }

    /**
     * Where no day's rate is known (in bitcoin, or before the rates come), every day takes today's rate: the chart is
     * the one in dollars, shown at today's rate, as before.
     */
    @Test fun withoutTheRatesOfPastDaysEveryDayTakesTodaysRate() {
        val unknown = display("BTC", 1.0 / 95_000, DisplayLedger.DayRates { null })
        assertEquals(daily, DisplaySeries.closes(daily, unknown))
        assertSamePoints(inDollars(), series(unknown))
        val shown = days(series(display("EUR", rate)))
        assertNotEquals("with the rates, other figures", days(inDollars())[1].value, shown[1].value)
    }

    /**
     * Only a past day's close takes the rate of its day: one of today, of a date that cannot be read, or of a day
     * whose rate is not a rate stays as it is.
     */
    @Test fun onlyThePastDaysWithARateChange() {
        val closes = mapOf(
            "bitcoin" to mapOf(
                "2025-02-26" to 100.0, "2025-02-27" to 100.0, "2025-02-28" to 100.0, "2025-03-01" to 100.0,
                "27.02.2025" to 100.0,
            ),
        )
        val everyDay = DisplayLedger.DayRates { 0.5 }
        val shown = DisplaySeries.closes(closes, display("EUR", rate, everyDay))!!.getValue("bitcoin")
        assertEquals(100.0 * 0.5 / rate, shown.getValue("2025-02-27"), 1e-9)
        assertEquals("today keeps today's rate", 100.0, shown.getValue("2025-03-01"), 0.0)
        assertEquals(100.0, shown.getValue("27.02.2025"), 0.0)
        val broken = DisplayLedger.DayRates { day ->
            mapOf("2025-02-26" to Double.POSITIVE_INFINITY, "2025-02-27" to -1.0, "2025-02-28" to 0.0)[day.toString()]
        }
        val kept = DisplaySeries.closes(closes, display("EUR", rate, broken))!!.getValue("bitcoin")
        assertEquals("a rate that is not a rate is not taken", closes.getValue("bitcoin"), kept)
    }

    private fun cents(amount: Double) = Math.round(amount * 100) / 100.0

    private fun assertSamePoints(expected: PerformanceSeries, actual: PerformanceSeries) {
        for (horizon in listOf(PerformanceSeries.H_DAY, PerformanceSeries.H_ALL)) {
            val want = expected.frame(horizon).points
            val got = actual.frame(horizon).points
            assertEquals(horizon, want.size, got.size)
            want.zip(got).forEach { (w, g) ->
                assertEquals(w.at, g.at)
                assertEquals(w.value as Any?, g.value as Any?)
                assertEquals(w.invested, g.invested, 0.0)
                assertEquals(w.grossInvested, g.grossInvested, 0.0)
                assertEquals(w.realized, g.realized, 0.0)
                assertEquals(w.growth, g.growth, 0.0)
                assertEquals(w.price as Any?, g.price as Any?)
                assertEquals(w.average as Any?, g.average as Any?)
                assertEquals(w.excluded, g.excluded)
            }
        }
    }
}
