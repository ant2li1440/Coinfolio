package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * Golden figures for the market prices a performance point is valued at and for the time-weighted return
 * chained from point to point. Every expected value was worked out by hand before the code was run; a change
 * to any of them changes what the charts and the return show, so they must not be "updated to match".
 *
 * Now is 2025-03-01 12:00 UTC. Daily closes are keyed by date, hourly closes by the epoch second of the close.
 */
public class PerformanceGoldenTest {
    private static final long DAY = PerformanceSeries.DAY_MS;
    private static final long HOUR = PerformanceSeries.HOUR_MS;
    private static final long NOW = hour("2025-03-01", 12);
    private static final double CENT = 0.005;
    private static final double EXACT = 1e-12;

    private static long hour(String date, int hour) {
        return LocalDate.parse(date).toEpochDay() * DAY + hour * HOUR;
    }

    private static Map<String, Double> daily(Object... dateAndPrice) {
        Map<String, Double> out = new HashMap<>();
        for (int i = 0; i < dateAndPrice.length; i += 2)
            out.put((String) dateAndPrice[i], ((Number) dateAndPrice[i + 1]).doubleValue());
        return out;
    }

    /** The same daily close from [from] through 2025-02-28, the last completed day. */
    private static Map<String, Double> flat(String from, double price) {
        Map<String, Double> out = new HashMap<>();
        for (LocalDate d = LocalDate.parse(from); d.isBefore(LocalDate.parse("2025-03-01")); d = d.plusDays(1))
            out.put(d.toString(), price);
        return out;
    }

    private static Map<Long, Double> hourly(long close, double price) {
        Map<Long, Double> out = new HashMap<>();
        out.put(close / 1000, price);
        return out;
    }

    private static Map<String, Map<String, Double>> btc(Map<String, Double> closes) {
        return Collections.singletonMap("bitcoin", closes);
    }

    private static Portfolio.Purchase buy(String id, String coin, double quantity, double price, String date) {
        return new Portfolio.Purchase(id, coin, quantity, price, date, quantity * price);
    }

    private static PerformanceSeries series(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> ops,
                                            Map<String, Map<String, Double>> daily,
                                            Map<String, Map<Long, Double>> hourly) {
        return PerformanceSeries.build(buys, ops, daily, hourly, Collections.emptyMap(), 0, NOW, null);
    }

    private static PerformanceSeries.Point at(PerformanceSeries.Frame frame, long at) {
        for (PerformanceSeries.Point p : frame.points) if (p.at == at) return p;
        throw new AssertionError("no point at " + at);
    }

    /** The point closing [date]: the last millisecond of that UTC day. */
    private static PerformanceSeries.Point day(PerformanceSeries.Frame frame, String date) {
        return at(frame, (LocalDate.parse(date).toEpochDay() + 1) * DAY - 1);
    }

    private static final List<String> NONE = Collections.emptyList();
    private static final List<String> BTC = Collections.singletonList("bitcoin");

    @Test public void thePriceAtAMomentIsTheHourlyCloseThenThePreviousDaysClose() {
        long at = hour("2025-03-01", 10) + 30 * 60_000L;
        Map<String, Map<String, Double>> closes = btc(daily("2025-02-28", 90, "2025-03-01", 95));
        // The close of the hour it falls in, ahead of any daily close.
        assertEquals(101, PerformanceSeries.priceAt(closes,
                Collections.singletonMap("bitcoin", hourly(hour("2025-03-01", 10), 101)), "bitcoin", at), EXACT);
        // An hourly close is carried for three hours, not four.
        assertEquals(97, PerformanceSeries.priceAt(closes,
                Collections.singletonMap("bitcoin", hourly(hour("2025-03-01", 7), 97)), "bitcoin", at), EXACT);
        assertEquals(90, PerformanceSeries.priceAt(closes,
                Collections.singletonMap("bitcoin", hourly(hour("2025-03-01", 6), 96)), "bitcoin", at), EXACT);
        // A zero hourly close is skipped for the hour before it.
        Map<Long, Double> zero = hourly(hour("2025-03-01", 10), 0);
        zero.put(hour("2025-03-01", 9) / 1000, 99.0);
        assertEquals(99, PerformanceSeries.priceAt(closes, Collections.singletonMap("bitcoin", zero), "bitcoin", at),
                EXACT);
        // Without an hourly close: the previous day's close, never today's.
        assertEquals(90, PerformanceSeries.priceAt(closes, null, "bitcoin", at), EXACT);
        // A daily close is carried for seven days, not eight, and a zero close is skipped.
        assertEquals(80, PerformanceSeries.priceAt(btc(daily("2025-02-21", 80)), null, "bitcoin", at), EXACT);
        assertNull(PerformanceSeries.priceAt(btc(daily("2025-02-20", 79)), null, "bitcoin", at));
        assertEquals(88, PerformanceSeries.priceAt(btc(daily("2025-02-28", 0, "2025-02-27", 88)), null, "bitcoin", at),
                EXACT);
        assertNull(PerformanceSeries.priceAt(null, null, "bitcoin", at));
    }

    @Test public void aDailyCloseIsCarriedForSevenDaysAsAnEstimateThenTheCoinIsLeftOut() {
        PerformanceSeries.Frame all = series(
                Collections.singletonList(buy("p1", "bitcoin", 1, 100, "2025-02-20")), NONE_OPS,
                btc(daily("2025-02-20", 100, "2025-02-21", 110, "2025-02-22", 0)), null).frame(PerformanceSeries.H_ALL);
        assertEquals(110, day(all, "2025-02-21").value, CENT);
        assertEquals(NONE, day(all, "2025-02-21").estimated);
        // 2025-02-22 closed at zero: that close is skipped and the day before is carried.
        assertEquals(110, day(all, "2025-02-22").value, CENT);
        assertEquals(BTC, day(all, "2025-02-22").estimated);
        assertEquals(110, day(all, "2025-02-28").value, CENT);   // seven days after the last close
        assertEquals(BTC, day(all, "2025-02-28").estimated);
        PerformanceSeries.Point today = at(all, NOW);              // eight days: nothing to value it at
        assertNull(today.value);
        assertEquals(BTC, today.excluded);
    }

    @Test public void anHourlyCloseIsCarriedForThreeHoursAsAnEstimateThenTheCoinIsLeftOut() {
        PerformanceSeries.Frame lastDay = series(
                Collections.singletonList(buy("p1", "bitcoin", 1, 100, "2025-02-20")), NONE_OPS,
                btc(flat("2025-02-20", 100)),
                Collections.singletonMap("bitcoin", hourly(hour("2025-03-01", 8), 120))).frame(PerformanceSeries.H_DAY);
        assertEquals(24, lastDay.points.size());
        PerformanceSeries.Point eight = at(lastDay, hour("2025-03-01", 8));
        assertEquals(120, eight.value, CENT);
        assertEquals(NONE, eight.estimated);
        for (int h = 9; h <= 11; h++) {
            PerformanceSeries.Point carried = at(lastDay, hour("2025-03-01", h));
            assertEquals(120, carried.value, CENT);
            assertEquals(BTC, carried.estimated);
        }
        PerformanceSeries.Point noon = at(lastDay, hour("2025-03-01", 12));
        assertNull(noon.value);
        assertEquals(BTC, noon.excluded);
        assertNull("no hourly close at all the hour before", at(lastDay, hour("2025-03-01", 7)).value);
    }

    /**
     * BTC and ETH, 1 each, bought 2025-02-20 at 100. On 2025-02-22 BTC closes at 110, ETH at 120, and 1 more BTC
     * is bought at 105. The step from 2025-02-21 (200 in all) is split at the purchase: BTC held before moves
     * to the trade price (1 · 105), ETH to the middle of its two values ((100 + 120) / 2 = 110):
     *   before = (105 + 110) / 200 = 1.075;  after = (220 + 120) / (215 + 105) = 340 / 320 = 1.0625;
     *   growth = 1.075 · 1.0625 = 1.1421875, a time-weighted return of 14.21875 %.
     */
    @Test public void onAPurchaseDayACoinWithoutATradeMovesToTheMiddleOfItsTwoValues() {
        Map<String, Map<String, Double>> closes = new HashMap<>();
        Map<String, Double> btc = flat("2025-02-20", 110), eth = flat("2025-02-20", 120);
        btc.put("2025-02-20", 100.0); btc.put("2025-02-21", 100.0);
        eth.put("2025-02-20", 100.0); eth.put("2025-02-21", 100.0);
        closes.put("bitcoin", btc); closes.put("ethereum", eth);
        PerformanceSeries.Frame all = series(Arrays.asList(
                buy("p1", "bitcoin", 1, 100, "2025-02-20"), buy("p2", "ethereum", 1, 100, "2025-02-20"),
                buy("p3", "bitcoin", 1, 105, "2025-02-22")), NONE_OPS, closes, null).frame(PerformanceSeries.H_ALL);
        assertEquals(1, day(all, "2025-02-21").growth, EXACT);
        PerformanceSeries.Point p = day(all, "2025-02-22");
        assertEquals(340, p.value, CENT);
        assertEquals(305, p.invested, CENT);
        assertEquals(1.1421875, p.growth, EXACT);
        assertEquals(14.21875, all.twr(p), 1e-9);
        assertEquals(1.1421875, day(all, "2025-02-28").growth, EXACT);   // flat prices after: no further return
    }

    /** A fee that takes every coin out is not a −100 % return: that step is left out and the growth stays. */
    @Test public void takingEveryCoinOutByAFeeKeepsTheGrowthReached() {
        Map<String, Double> closes = flat("2025-02-21", 120);
        closes.put("2025-02-20", 100.0);
        PerformanceSeries.Frame all = series(
                Collections.singletonList(buy("p1", "bitcoin", 1, 100, "2025-02-20")),
                Collections.singletonList(new Portfolio.BalanceOperation(
                        "f1", "bitcoin", Portfolio.FEE, -1, "2025-02-22", "withdrawal")),
                btc(closes), null).frame(PerformanceSeries.H_ALL);
        assertEquals(1.2, day(all, "2025-02-21").growth, EXACT);
        PerformanceSeries.Point out = day(all, "2025-02-22");
        assertEquals(0, out.value, CENT);
        assertEquals(1.2, out.growth, EXACT);
        assertEquals(20, all.twr(out), 1e-9);
        assertEquals(1.2, day(all, "2025-02-28").growth, EXACT);
    }

    /** More coins taken out than held: the balance is kept negative for the error, and never valued. */
    @Test public void aNegativeBalanceIsLeftOutInsteadOfValuedBelowZero() {
        PerformanceSeries s = PerformanceSeries.build(
                Collections.singletonList(buy("p1", "bitcoin", 1, 100, "2025-02-20")),
                Collections.singletonList(new Portfolio.BalanceOperation(
                        "f1", "bitcoin", Portfolio.FEE, -2, "2025-02-21", "")),
                btc(flat("2025-02-20", 100)), null, Collections.emptyMap(), 0, NOW, "bitcoin");
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        assertEquals(100, day(all, "2025-02-20").value, CENT);
        PerformanceSeries.Point overdrawn = day(all, "2025-02-21");
        assertNull(overdrawn.value);
        assertEquals(BTC, overdrawn.excluded);
        assertNull("no quantity is shown for a negative balance", overdrawn.quantity);
        assertTrue(overdrawn.price != null && overdrawn.price == 100);
    }

    private static final List<Portfolio.BalanceOperation> NONE_OPS = Collections.emptyList();
}
