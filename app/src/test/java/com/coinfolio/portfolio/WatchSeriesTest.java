package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.Test;

/** The price history of a coin the portfolio has no records of (WatchSeries): prices, and nothing else. */
public class WatchSeriesTest {
    private static final long DAY = PerformanceSeries.DAY_MS;
    private static final long HOUR = PerformanceSeries.HOUR_MS;
    private static final long NOW = LocalDate.parse("2025-03-01").toEpochDay() * DAY + 12 * HOUR + 600_000;
    private static final double EPS = 1e-9;
    private static final String COIN = "binancecoin";
    private static final List<String> IT = Collections.singletonList(COIN);

    /** A close of {@code price} for every day from {@code from} to the day before NOW, with overrides (null: none). */
    private static Map<String, Double> closes(String from, double price, Object... overrides) {
        Map<String, Double> out = new HashMap<>();
        for (LocalDate d = LocalDate.parse(from); d.isBefore(LocalDate.parse("2025-03-01")); d = d.plusDays(1))
            out.put(d.toString(), price);
        for (int i = 0; i < overrides.length; i += 2) {
            if (overrides[i + 1] == null) out.remove((String) overrides[i]);
            else out.put((String) overrides[i], ((Number) overrides[i + 1]).doubleValue());
        }
        return out;
    }

    private static PerformanceSeries series(Map<String, Double> daily, Double live) {
        return WatchSeries.build(daily, Collections.emptyMap(), live, NOW - 60_000, NOW, COIN);
    }

    private static PerformanceSeries.Point on(PerformanceSeries.Frame frame, String date) {
        long end = (LocalDate.parse(date).toEpochDay() + 1) * DAY - 1;
        for (PerformanceSeries.Point p : frame.points) if (p.at == end) return p;
        throw new AssertionError("no point for " + date);
    }

    @Test public void theDaysRunFromTheFirstCloseToNowEachAtItsClose() {
        PerformanceSeries s = series(closes("2025-01-01", 100, "2025-02-10", 110), 120.0);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        // January and February, then now.
        assertEquals(31 + 28 + 1, all.points.size());
        assertEquals(60, s.span());
        assertFalse(s.isEmpty());
        assertTrue(all.prices);
        assertFalse(all.hourly);
        assertEquals(100, all.points.get(0).price, EPS);
        assertSame(all.points.get(0), on(all, "2025-01-01"));
        assertEquals(110, on(all, "2025-02-10").price, EPS);
        PerformanceSeries.Point last = all.points.get(all.points.size() - 1);
        assertTrue(last.live);
        assertEquals(NOW, last.at);
        assertEquals(120, last.price, EPS);
        assertTrue(last.estimated.isEmpty());
        assertSame(all.points.get(0), all.firstPriced());
        assertSame(all.points.get(0), all.firstShown());
        assertEquals(20, all.priceChange(last), EPS);
        assertEquals(10, all.priceChange(on(all, "2025-02-10")), EPS);
        assertEquals(0, all.priceChange(all.points.get(0)), EPS);
    }

    @Test public void aPointSaysAPriceAndNothingOfAValueOrAResult() {
        PerformanceSeries.Frame all = series(closes("2025-01-01", 100), 120.0).frame(PerformanceSeries.H_ALL);
        assertTrue(all.trades.isEmpty());
        assertTrue(all.bars().isEmpty());
        assertNull(all.firstValued());
        assertNull(all.lastValued());
        for (PerformanceSeries.Point p : all.points) {
            assertNotNull(p.price);
            assertFalse(p.valued());
            assertNull(p.value);
            assertNull(p.quantity);
            assertNull(p.average);
            assertNull(p.cost);
            assertNull(p.breakEven());
            assertNull(p.profit());
            assertNull(p.roi());
            assertNull(all.twr(p));
            assertNull(all.profitChange(p));
            assertEquals(0, p.invested, 0);
            assertEquals(0, p.grossInvested, 0);
            assertEquals(0, p.realized, 0);
            assertEquals(1, p.growth, 0);
            assertTrue(p.excluded.isEmpty());
        }
    }

    @Test public void aMissingCloseIsCarriedForSevenDaysThenThePointHasNoPrice() {
        Object[] gap = new Object[20];
        for (int i = 0; i < 10; i++) {
            gap[2 * i] = LocalDate.parse("2025-02-01").plusDays(i).toString();
            gap[2 * i + 1] = null;
        }
        Map<String, Double> daily = closes("2025-01-01", 100, gap);
        daily.put("2025-01-31", 90.0);
        PerformanceSeries.Frame all = series(daily, 120.0).frame(PerformanceSeries.H_ALL);
        assertTrue(on(all, "2025-01-31").estimated.isEmpty());
        for (String carried : new String[]{"2025-02-01", "2025-02-07"}) {
            assertEquals(90, on(all, carried).price, EPS);
            assertEquals(IT, on(all, carried).estimated);
            assertTrue(on(all, carried).excluded.isEmpty());
        }
        for (String none : new String[]{"2025-02-08", "2025-02-10"}) {
            assertNull(on(all, none).price);
            assertEquals(IT, on(all, none).excluded);
            assertTrue(on(all, none).estimated.isEmpty());
        }
        assertEquals(100, on(all, "2025-02-11").price, EPS);
        // The change is counted from the first price of the frame, and a point without a price has none.
        assertNull(all.priceChange(on(all, "2025-02-09")));
        assertEquals(-10, all.priceChange(on(all, "2025-01-31")), EPS);
    }

    @Test public void withoutACloseThereIsOnlyNow() {
        PerformanceSeries live = series(Collections.emptyMap(), 120.0);
        PerformanceSeries.Frame all = live.frame(PerformanceSeries.H_ALL);
        assertEquals(1, all.points.size());
        assertEquals(1, live.span());
        assertEquals(120, all.firstShown().price, EPS);
        assertEquals(0, all.priceChange(all.firstShown()), EPS);

        PerformanceSeries.Frame none = series(null, null).frame(PerformanceSeries.H_ALL);
        assertEquals(1, none.points.size());
        assertNull(none.points.get(0).price);
        assertEquals(IT, none.points.get(0).excluded);
        assertNull(none.firstPriced());
        assertNull(none.firstShown());
        assertNull(none.priceChange(none.points.get(0)));
        assertTrue(none.prices);
    }

    @Test public void closesThatAreNoPricesOrOfNoDayAreLeftOut() {
        Map<String, Double> daily = new HashMap<>(closes("2025-02-20", 100));
        daily.put("2025-02-01", 0.0);
        daily.put("2025-02-02", -5.0);
        daily.put("2025-02-03", Double.NaN);
        daily.put("2025-02-04", null);
        daily.put("yesterday", 70.0);
        // A close of today or of a day to come is not a day of the history: now is.
        daily.put("2025-03-01", 300.0);
        daily.put("2025-03-02", 400.0);
        PerformanceSeries.Frame all = series(daily, 120.0).frame(PerformanceSeries.H_ALL);
        assertEquals(9 + 1, all.points.size());
        assertSame(all.points.get(0), on(all, "2025-02-20"));
        assertEquals(120, all.points.get(9).price, EPS);
    }

    @Test public void nowIsTheLiveQuoteWhileFreshThenTheNewerCloseThenTheStaleQuote() {
        Map<String, Double> daily = closes("2025-02-01", 100);
        long lastClose = NOW / HOUR * HOUR;
        Map<Long, Double> hours = new HashMap<>();
        for (long c = lastClose - 30 * HOUR; c <= lastClose; c += HOUR) hours.put(c / 1000, 105.0);

        PerformanceSeries.Point fresh = last(WatchSeries.build(daily, hours, 120.0, NOW - 6 * HOUR, NOW, COIN));
        assertEquals(120, fresh.price, EPS);
        assertTrue(fresh.estimated.isEmpty());

        // A quote older than the hourly close may be carried gives way to that close.
        PerformanceSeries.Point closed = last(WatchSeries.build(daily, hours, 120.0, NOW - 3 * DAY, NOW, COIN));
        assertEquals(105, closed.price, EPS);
        assertTrue(closed.estimated.isEmpty());

        // A stale quote without a newer close is the last price known.
        PerformanceSeries.Point stale = last(WatchSeries.build(daily, null, 120.0, NOW - 7 * HOUR, NOW, COIN));
        assertEquals(120, stale.price, EPS);
        assertEquals(IT, stale.estimated);

        // Without a quote, the latest close of an hour; without that, the last daily close carried.
        assertEquals(105, last(WatchSeries.build(daily, hours, null, 0, NOW, COIN)).price, EPS);
        PerformanceSeries.Point carried = last(WatchSeries.build(daily, null, null, 0, NOW, COIN));
        assertEquals(100, carried.price, EPS);
        assertEquals(IT, carried.estimated);
        assertTrue(carried.live);
    }

    private static PerformanceSeries.Point last(PerformanceSeries series) {
        List<PerformanceSeries.Point> points = series.frame(PerformanceSeries.H_ALL).points;
        return points.get(points.size() - 1);
    }

    @Test public void theHoursAreTheClosesOfTheLastDayThenNow() {
        long lastClose = NOW / HOUR * HOUR;
        Map<Long, Double> hours = new HashMap<>();
        for (long c = lastClose - 30 * HOUR; c <= lastClose; c += HOUR) {
            hours.put(c / 1000, 100.0 + (c - lastClose) / (double) HOUR);
        }
        // Five closes are missing: three are carried, two have no price.
        for (int back = 10; back < 15; back++) hours.remove((lastClose - back * HOUR) / 1000);
        PerformanceSeries.Frame day = WatchSeries.build(closes("2025-02-01", 90), hours, 101.0, NOW - 60_000, NOW, COIN)
                .frame(PerformanceSeries.H_DAY);
        assertTrue(day.hourly);
        assertTrue(day.prices);
        assertEquals(24 + 1, day.points.size());
        assertEquals(lastClose - 23 * HOUR, day.points.get(0).at);
        assertEquals(100 - 23, day.points.get(0).price, EPS);
        assertEquals(100, day.points.get(23).price, EPS);
        assertEquals(101, day.points.get(24).price, EPS);
        assertTrue(day.points.get(24).live);
        // 14, 13 and 12 hours back are the close of 15 hours back, carried; 11 and 10 have none.
        for (int back = 12; back <= 14; back++) {
            assertEquals(100 - 15, day.points.get(23 - back).price, EPS);
            assertEquals(IT, day.points.get(23 - back).estimated);
        }
        for (int back = 10; back <= 11; back++) {
            assertNull(day.points.get(23 - back).price);
            assertEquals(IT, day.points.get(23 - back).excluded);
        }
        assertEquals(100 * (101.0 / 77 - 1), day.priceChange(day.points.get(24)), EPS);
    }

    @Test public void aPeriodIsTheLastDaysOfTheSeriesAndCountsTheChangeFromItsFirst() {
        Map<String, Double> daily = closes("2024-01-01", 100, "2025-02-23", 80);
        PerformanceSeries s = series(daily, 120.0);
        PerformanceSeries.Frame week = s.frame(PerformanceSeries.H_WEEK);
        assertEquals(7, week.points.size());
        assertTrue(week.prices);
        assertSame(week.points.get(0), on(week, "2025-02-23"));
        assertEquals(50, week.priceChange(week.points.get(6)), EPS);
        // A window between the periods, as two fingers stretch the chart to it.
        PerformanceSeries.Frame ten = s.frame(10);
        assertEquals(10, ten.points.size());
        assertTrue(ten.prices);
        assertEquals(20, ten.priceChange(ten.points.get(9)), EPS);
        // And one moved into the past: 10 days that end 3 days before today, from 17 to 26 February.
        PerformanceSeries.Frame past = s.frame(10, 3);
        assertEquals(10, past.points.size());
        assertTrue(past.prices);
        assertSame(past.points.get(6), on(past, "2025-02-23"));
        assertEquals("100 on 17 February, 80 on the 23rd", -20, past.priceChange(past.points.get(6)), EPS);
        assertEquals(0, past.priceChange(past.points.get(9)), EPS);
        assertEquals(366 + 31 + 28 + 1, s.frame(PerformanceSeries.H_3Y).points.size());
        assertEquals(364 + 1, s.frame(PerformanceSeries.H_YEAR).points.size());
    }

    @Test public void aSeriesOfRecordsIsNotOneOfPricesAlone() {
        Portfolio.Purchase buy = new Portfolio.Purchase("a", COIN, 1, 100, "2025-01-01", 100);
        PerformanceSeries s = PerformanceSeries.build(Collections.singletonList(buy), Collections.emptyList(),
                Collections.singletonMap(COIN, closes("2025-01-01", 100)), Collections.emptyMap(),
                Collections.singletonMap(COIN, 120.0), NOW - 60_000, NOW, COIN);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        assertFalse(all.prices);
        assertFalse(s.frame(PerformanceSeries.H_DAY).prices);
        assertFalse(s.frame(10).prices);
        assertSame(all.firstValued(), all.firstShown());
        // The frame other code builds by hand is one of records too.
        assertFalse(new PerformanceSeries.Frame(all.points, all.trades, all.start, all.end, false).prices);
        assertEquals(20, all.priceChange(all.lastValued()), EPS);
    }
}
