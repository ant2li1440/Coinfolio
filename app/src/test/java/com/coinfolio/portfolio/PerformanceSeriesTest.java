package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.Test;

public class PerformanceSeriesTest {
    private static final long DAY = PerformanceSeries.DAY_MS;
    private static final long NOW = LocalDate.parse("2025-03-01").toEpochDay() * DAY + 12 * 3_600_000L;
    private static final double EPS = 1e-9;

    private static Portfolio.Purchase buy(String id, String coin, double qty, double price, String date) {
        return new Portfolio.Purchase(id, coin, qty, price, date, qty * price);
    }

    /** Constant price from {@code from} to the day before NOW, with optional overrides. */
    private static Map<String, Double> prices(String from, double price, Object... overrides) {
        Map<String, Double> out = new HashMap<>();
        for (LocalDate d = LocalDate.parse(from); d.isBefore(LocalDate.parse("2025-03-01")); d = d.plusDays(1))
            out.put(d.toString(), price);
        for (int i = 0; i < overrides.length; i += 2) {
            if (overrides[i + 1] == null) out.remove((String) overrides[i]);
            else out.put((String) overrides[i], ((Number) overrides[i + 1]).doubleValue());
        }
        return out;
    }

    private static PerformanceSeries series(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> ops,
                                            Map<String, Map<String, Double>> daily, Map<String, Double> live,
                                            String coin) {
        return PerformanceSeries.build(buys, ops, daily, Collections.emptyMap(), live, NOW - 60_000, NOW, coin);
    }

    private static PerformanceSeries.Point on(PerformanceSeries.Frame frame, String date) {
        long end = (LocalDate.parse(date).toEpochDay() + 1) * DAY - 1;
        for (PerformanceSeries.Point p : frame.points) if (p.at == end) return p;
        throw new AssertionError("no point for " + date);
    }

    @Test public void aTopUpIsAFlowNotGrowth() {
        List<Portfolio.Purchase> buys = Arrays.asList(
                buy("a", "bitcoin", 1, 100, "2025-01-01"), buy("b", "bitcoin", 1, 100, "2025-01-10"));
        PerformanceSeries s = series(buys, Collections.emptyList(),
                Collections.singletonMap("bitcoin", prices("2024-12-01", 100)),
                Collections.singletonMap("bitcoin", 100.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        assertEquals(100, on(all, "2025-01-09").value, EPS);
        assertEquals(200, on(all, "2025-01-10").value, EPS);
        assertEquals(200, on(all, "2025-01-10").invested, EPS);
        for (PerformanceSeries.Point p : all.points) {
            assertEquals(0, p.profit(), EPS);
            assertEquals(0, all.twr(p), EPS);
        }
        assertTrue(all.points.get(all.points.size() - 1).live);
    }

    @Test public void priceMovesAreProfitAndReturn() {
        PerformanceSeries s = series(Collections.singletonList(buy("a", "bitcoin", 1, 100, "2025-01-01")),
                Collections.emptyList(),
                Collections.singletonMap("bitcoin", prices("2025-01-01", 110, "2025-01-01", 100)),
                Collections.singletonMap("bitcoin", 110.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point p = on(all, "2025-01-02");
        assertEquals(10, p.profit(), EPS);
        assertEquals(10, p.roi(), EPS);
        assertEquals(10, all.twr(p), 1e-9);
    }

    @Test public void buyingTheDipSeparatesMoneyReturnFromPortfolioReturn() {
        List<Portfolio.Purchase> buys = Arrays.asList(
                buy("a", "bitcoin", 1, 100, "2025-01-01"), buy("b", "bitcoin", 2, 50, "2025-01-02"));
        PerformanceSeries s = series(buys, Collections.emptyList(),
                Collections.singletonMap("bitcoin", prices("2025-01-01", 75, "2025-01-01", 100, "2025-01-02", 50)),
                Collections.singletonMap("bitcoin", 75.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point dip = on(all, "2025-01-02"), after = on(all, "2025-01-03");
        assertEquals(-50, all.twr(dip), 1e-9);            // the original coin halved, new money bought at the low
        assertEquals(225, after.value, EPS);
        assertEquals(200, after.invested, EPS);
        assertEquals(12.5, after.roi(), 1e-9);              // my money: +12.5%
        assertEquals(-25, all.twr(after), 1e-9);            // the holding itself: -50% then +50%
    }

    @Test public void topUpAfterAGainDoesNotInflateTheReturn() {
        // 100 held, deposit 10 000 at 100, close 101: both old and new money earned 1%.
        List<Portfolio.Purchase> buys = Arrays.asList(
                buy("a", "bitcoin", 1, 100, "2025-01-01"), buy("b", "bitcoin", 100, 100, "2025-01-02"));
        PerformanceSeries s = series(buys, Collections.emptyList(),
                Collections.singletonMap("bitcoin", prices("2025-01-01", 101, "2025-01-01", 100)),
                Collections.singletonMap("bitcoin", 101.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        assertEquals(1, all.twr(on(all, "2025-01-02")), 1e-9);
        assertEquals(101, on(all, "2025-01-02").profit(), 1e-6);
    }

    @Test public void shortGapsAreCarriedForwardAndMarkedEstimated() {
        List<Portfolio.Purchase> buys = Arrays.asList(
                buy("a", "bitcoin", 1, 100, "2025-01-01"), buy("b", "ethereum", 10, 10, "2025-01-01"));
        Map<String, Map<String, Double>> daily = new HashMap<>();
        daily.put("bitcoin", prices("2025-01-01", 100));
        daily.put("ethereum", prices("2025-01-01", 10, "2025-01-05", null, "2025-01-06", null, "2025-01-07", null));
        PerformanceSeries.Frame all = series(buys, Collections.emptyList(), daily,
                Collections.emptyMap(), null).frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point gap = on(all, "2025-01-06");
        assertEquals(200, gap.value, EPS);                  // no fake crash
        assertEquals(Collections.singletonList("ethereum"), gap.estimated);
        assertTrue(gap.excluded.isEmpty());
        assertTrue(on(all, "2025-01-08").estimated.isEmpty());
    }

    @Test public void longGapsExcludeTheCoinFromValueAndInvestedAlike() {
        List<Portfolio.Purchase> buys = Arrays.asList(
                buy("a", "bitcoin", 1, 100, "2025-01-01"), buy("b", "ethereum", 10, 10, "2025-01-01"));
        Map<String, Map<String, Double>> daily = new HashMap<>();
        daily.put("bitcoin", prices("2025-01-01", 100, "2025-01-20", 120, "2025-01-21", 120));
        Object[] holes = new Object[24];
        for (int i = 0; i < 12; i++) { holes[2 * i] = LocalDate.parse("2025-01-10").plusDays(i).toString(); holes[2 * i + 1] = null; }
        daily.put("ethereum", prices("2025-01-01", 10, holes));
        PerformanceSeries.Frame all = series(buys, Collections.emptyList(), daily,
                Collections.emptyMap(), null).frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point excluded = on(all, "2025-01-20");
        assertEquals(Collections.singletonList("ethereum"), excluded.excluded);
        assertEquals(120, excluded.value, EPS);
        assertEquals(100, excluded.invested, EPS);
        assertEquals(20, excluded.profit(), EPS);
        assertEquals(20, all.twr(excluded), 1e-9);         // the gap itself is not a loss
        PerformanceSeries.Point back = on(all, "2025-01-22");
        assertTrue(back.excluded.isEmpty());
        assertEquals(200, back.value, EPS);
        assertEquals(0, all.twr(back), 1e-9);              // bitcoin back to 100, ethereum flat
    }

    @Test public void feesLowerTheReturnWithoutCashFlow() {
        PerformanceSeries.Frame all = series(Collections.singletonList(buy("a", "bitcoin", 1, 100, "2025-01-01")),
                Collections.singletonList(new Portfolio.BalanceOperation("f", "bitcoin", "fee", -0.1, "2025-01-03", "")),
                Collections.singletonMap("bitcoin", prices("2025-01-01", 100)),
                Collections.emptyMap(), null).frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point p = on(all, "2025-01-03");
        assertEquals(90, p.value, EPS);
        assertEquals(100, p.invested, EPS);
        assertEquals(-10, all.twr(p), 1e-9);
    }

    @Test public void coinScopeCarriesPriceAverageAndBreakEven() {
        List<Portfolio.Purchase> buys = Arrays.asList(
                new Portfolio.Purchase("a", "bitcoin", 1, 100, "2025-01-01", 101),
                buy("b", "bitcoin", 1, 50, "2025-01-05"), buy("c", "ethereum", 1, 10, "2025-01-02"));
        Map<String, Map<String, Double>> daily = new HashMap<>();
        daily.put("bitcoin", prices("2025-01-01", 80));
        daily.put("ethereum", prices("2025-01-01", 10));
        PerformanceSeries.Frame all = series(buys, Collections.emptyList(), daily,
                Collections.singletonMap("bitcoin", 80.0), "bitcoin").frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point p = on(all, "2025-01-06");
        assertEquals(80, p.price, EPS);
        assertEquals(75, p.average, EPS);
        assertEquals(75.5, p.breakEven(), EPS);
        assertEquals(2, p.quantity, EPS);
        assertEquals(2, all.trades.size());
        for (PerformanceSeries.Trade t : all.trades) assertEquals("bitcoin", t.coin);
    }

    @Test public void historySpansSeveralYearsAndHorizonsCutIt() {
        PerformanceSeries s = series(Collections.singletonList(buy("a", "bitcoin", 1, 100, "2021-06-01")),
                Collections.emptyList(), Collections.singletonMap("bitcoin", prices("2021-06-01", 100)),
                Collections.singletonMap("bitcoin", 100.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL), three = s.frame(PerformanceSeries.H_3Y),
                year = s.frame(PerformanceSeries.H_YEAR);
        assertTrue(all.points.size() > 1300);
        assertEquals(LocalDate.parse("2021-06-01").toEpochDay() * DAY, all.start);
        assertEquals(LocalDate.parse("2022-03-02").toEpochDay() * DAY, three.start);
        assertTrue(year.points.size() <= 366);
        for (PerformanceSeries.Point p : all.points) assertNotNull(p.value);
    }

    /** The points of [frame], as the moments they stand for. */
    private static List<Long> moments(PerformanceSeries.Frame frame) {
        List<Long> out = new ArrayList<>();
        for (PerformanceSeries.Point p : frame.points) out.add(p.at);
        return out;
    }

    /**
     * A frame of a number of days is the window two fingers stretch the chart to: 7 days are the 7 day period, the
     * whole span is the whole history, and a number between them is the days from that many ago to today, counted
     * as the periods are (the return starts from the window's first day).
     */
    @Test public void aFrameOfANumberOfDaysIsTheLastDaysOfTheHistory() {
        PerformanceSeries s = series(Collections.singletonList(buy("a", "bitcoin", 1, 100, "2024-12-01")),
                Collections.emptyList(), Collections.singletonMap("bitcoin", prices("2024-12-01", 100,
                        "2025-02-10", 200.0)), Collections.singletonMap("bitcoin", 220.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL), week = s.frame(PerformanceSeries.H_WEEK);
        assertEquals("1 Dec 2024 to 1 Mar 2025", 91, s.span());
        assertEquals(91, all.days());
        assertEquals(7, week.days());
        assertEquals(moments(week), moments(s.frame(7)));
        assertEquals(week.start, s.frame(7).start);
        assertEquals(moments(all), moments(s.frame(s.span())));
        assertEquals(all.start, s.frame(s.span()).start);

        PerformanceSeries.Frame twenty = s.frame(20);
        assertEquals(20, twenty.days());
        assertEquals("19 closes and today", 20, twenty.points.size());
        assertEquals(moments(all).subList(all.points.size() - 20, all.points.size()), moments(twenty));
        assertFalse(twenty.hourly);
        assertEquals(all.end, twenty.end);
        // 200 on 10 February (the window's first day), 220 now: +10% within the window, +120% in all.
        assertEquals(10, twenty.twr(twenty.lastValued()), 1e-6);
        assertEquals(120, all.twr(all.lastValued()), 1e-6);

        assertEquals("More days than there are: all of them", moments(all), moments(s.frame(500)));
        assertEquals("Not less than today", 1, s.frame(0).points.size());
    }

    /**
     * Days that end before today are a window two fingers have left on the chart of the past: it ends at the close
     * of its last day, has the closes of its days and the purchases made in them, and counts the return from its
     * first day, as a period does. It never starts before the history, and with no day before today left out it is
     * the frame of the last days.
     */
    @Test public void aFrameOfDaysThatEndBeforeTodayIsThoseDaysOfTheHistory() {
        PerformanceSeries s = series(Arrays.asList(buy("a", "bitcoin", 1, 100, "2024-12-01"),
                        buy("b", "bitcoin", 1, 100, "2025-02-05"), buy("c", "bitcoin", 1, 200, "2025-02-25")),
                Collections.emptyList(), Collections.singletonMap("bitcoin", prices("2024-12-01", 100,
                        "2025-01-31", 160.0, "2025-02-19", 200.0)), Collections.singletonMap("bitcoin", 220.0), null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        int points = all.points.size();
        assertEquals(91, points);

        // 20 days that end 10 days before 1 March: 31 January to 19 February.
        PerformanceSeries.Frame past = s.frame(20, 10);
        assertEquals(20, past.days());
        assertEquals(moments(all).subList(points - 30, points - 10), moments(past));
        assertEquals(LocalDate.parse("2025-01-31").toEpochDay() * DAY, past.start);
        assertEquals("The last moment of 19 February", LocalDate.parse("2025-02-20").toEpochDay() * DAY - 1, past.end);
        assertFalse(past.hourly);
        PerformanceSeries.Point last = past.points.get(past.points.size() - 1);
        assertFalse("A close, not the price of now", last.live);
        assertEquals("Two coins at 200", 400, last.value, EPS);
        assertSame(last, past.lastValued());
        // 160 at the close of 31 January, 200 at that of 19 February: +25% within the window, the purchase of
        // 5 February being a flow. In all: +100%.
        assertEquals(25, past.twr(last), 1e-6);
        assertEquals(100, all.twr(last), 1e-6);
        assertEquals("The purchase of 5 February alone, not those before or after", 1, past.trades.size());
        assertEquals("2025-02-05", past.trades.get(0).date);

        assertEquals("None left out: the last 20 days", moments(s.frame(20)), moments(s.frame(20, 0)));
        assertEquals(s.frame(20).end, s.frame(20, 0).end);
        assertEquals(moments(s.frame(20)), moments(s.frame(20, -3)));
        // Farther back than the history goes: its first 20 days.
        PerformanceSeries.Frame first = s.frame(20, 500);
        assertEquals(moments(all).subList(0, 20), moments(first));
        assertEquals(all.start, first.start);
        assertEquals(moments(first), moments(s.frame(20, 71)));
        assertEquals("One day later", moments(all).subList(1, 21), moments(s.frame(20, 70)));
        assertEquals("More days than there are: all of them", moments(all), moments(s.frame(500, 10)));
        assertEquals(all.end, s.frame(500, 10).end);
        assertEquals("Not less than a day", 1, s.frame(0, 5).points.size());
        assertEquals(on(all, "2025-02-24").at, s.frame(0, 5).points.get(0).at);
    }

    @Test public void theSpanOfAnEmptyHistoryIsToday() {
        PerformanceSeries s = series(Collections.emptyList(), Collections.emptyList(), Collections.emptyMap(),
                Collections.emptyMap(), null);
        assertEquals(1, s.span());
        assertTrue(s.frame(30).points.isEmpty());
        assertTrue(s.frame(30, 4).points.isEmpty());
    }

    @Test public void barsAddUpToTheProfitChangeOfTheFrame() {
        Map<String, Double> btc = new HashMap<>();
        LocalDate d = LocalDate.parse("2024-06-01");
        for (int i = 0; d.isBefore(LocalDate.parse("2025-03-01")); i++, d = d.plusDays(1))
            btc.put(d.toString(), 100 + 30 * Math.sin(i / 17.0));
        PerformanceSeries.Frame all = series(Collections.singletonList(buy("a", "bitcoin", 1, 100, "2024-06-01")),
                Collections.emptyList(), Collections.singletonMap("bitcoin", btc),
                Collections.singletonMap("bitcoin", 104.0), null).frame(PerformanceSeries.H_ALL);
        List<PerformanceSeries.Bar> bars = all.bars();
        assertEquals("month", bars.get(0).unit);
        assertEquals(10, bars.size());
        double sum = 0;
        for (PerformanceSeries.Bar b : bars) sum += b.profit;
        PerformanceSeries.Point last = all.lastValued();
        assertEquals(all.profitChange(last), sum, 1e-6);
    }

    @Test public void staleLiveQuotesAreEstimatedAndMissingOnesFallBack() {
        List<Portfolio.Purchase> buys = Collections.singletonList(buy("a", "bitcoin", 1, 100, "2025-01-01"));
        Map<String, Map<String, Double>> daily = Collections.singletonMap("bitcoin", prices("2025-01-01", 100));
        PerformanceSeries stale = PerformanceSeries.build(buys, Collections.emptyList(), daily, Collections.emptyMap(),
                Collections.singletonMap("bitcoin", 120.0), NOW - 7 * 3_600_000L, NOW, null);
        PerformanceSeries.Point live = stale.frame(PerformanceSeries.H_WEEK).lastValued();
        assertTrue(live.live);
        assertEquals(120, live.value, EPS);
        assertEquals(Collections.singletonList("bitcoin"), live.estimated);
        PerformanceSeries none = PerformanceSeries.build(buys, Collections.emptyList(), daily, Collections.emptyMap(),
                Collections.emptyMap(), 0, NOW, null);
        assertEquals(100, none.frame(PerformanceSeries.H_WEEK).lastValued().value, EPS);
    }

    @Test public void aStaleLiveQuoteDoesNotOverrideANewerHourlyClose() {
        long lastClose = NOW / 3_600_000L * 3_600_000L;
        Map<Long, Double> hours = new HashMap<>();
        for (long c = lastClose - 30 * 3_600_000L; c <= lastClose; c += 3_600_000L) hours.put(c / 1000, 100.0);
        PerformanceSeries s = PerformanceSeries.build(
                Collections.singletonList(buy("a", "bitcoin", 1, 100, "2025-01-01")), Collections.emptyList(),
                Collections.singletonMap("bitcoin", prices("2025-01-01", 100)),
                Collections.singletonMap("bitcoin", hours), Collections.singletonMap("bitcoin", 140.0),
                NOW - 3 * 86_400_000L, NOW + 600_000, null);
        PerformanceSeries.Point live = s.frame(PerformanceSeries.H_DAY).lastValued();
        assertTrue(live.live);
        assertEquals(100, live.value, EPS);
        assertTrue(live.estimated.isEmpty());
        assertEquals(100, s.frame(PerformanceSeries.H_WEEK).lastValued().value, EPS);
    }

    @Test public void hourlyFrameCoversTheLastDay() {
        Map<Long, Double> hours = new HashMap<>();
        long lastClose = NOW / 3_600_000L * 3_600_000L;
        for (long c = lastClose - 30 * 3_600_000L; c <= lastClose; c += 3_600_000L) hours.put(c / 1000, 100.0 + (c - lastClose) / 3_600_000.0);
        PerformanceSeries s = PerformanceSeries.build(
                Collections.singletonList(buy("a", "bitcoin", 1, 100, "2025-01-01")), Collections.emptyList(),
                Collections.singletonMap("bitcoin", prices("2025-01-01", 100)),
                Collections.singletonMap("bitcoin", hours), Collections.singletonMap("bitcoin", 100.5),
                NOW + 1_740_000, NOW + 1_800_000, null);
        PerformanceSeries.Frame day = s.frame(PerformanceSeries.H_DAY);
        assertTrue(day.hourly);
        assertEquals(25, day.points.size());
        assertEquals(77, day.points.get(0).value, EPS);
        assertEquals(100.5, day.lastValued().value, EPS);
    }

    @Test public void emptyLedgerHasNoPoints() {
        PerformanceSeries s = series(Collections.emptyList(), Collections.emptyList(),
                Collections.emptyMap(), Collections.emptyMap(), null);
        assertTrue(s.isEmpty());
        assertTrue(s.frame(PerformanceSeries.H_ALL).points.isEmpty());
    }
}
