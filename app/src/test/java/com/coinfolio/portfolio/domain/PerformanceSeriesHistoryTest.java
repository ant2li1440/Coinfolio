package com.coinfolio.portfolio.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;

/**
 * Daily history with fees, late purchases and missing quotes. These scenarios used to run
 * against HistoricalReconstruction, which the app never used; they now pin down how
 * PerformanceSeries, the engine behind the charts, treats the same ledgers.
 */
public class PerformanceSeriesHistoryTest {
    private static final double CENT = 0.005;

    private static long noon(String date) {
        return LocalDate.parse(date).toEpochDay() * PerformanceSeries.DAY_MS + 12 * PerformanceSeries.HOUR_MS;
    }

    private static TreeMap<String, PerformanceSeries.Point> days(PerformanceSeries series) {
        TreeMap<String, PerformanceSeries.Point> out = new TreeMap<>();
        for (PerformanceSeries.Point p : series.frame(PerformanceSeries.H_ALL).points)
            if (!p.live) out.put(LocalDate.ofEpochDay(Math.floorDiv(p.at, PerformanceSeries.DAY_MS)).toString(), p);
        return out;
    }

    private static PerformanceSeries build(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> ops,
                                           Map<String, Map<String, Double>> daily, String today, String coin) {
        long now = noon(today);
        return PerformanceSeries.build(buys, ops, daily, Collections.emptyMap(), Collections.emptyMap(), now, now, coin);
    }

    @Test public void latePurchaseFeesAndMissingPrices() {
        List<Portfolio.Purchase> ledger = Arrays.asList(
            new Portfolio.Purchase("b", "bitcoin", 2, 10, "2021-10-30", 22),
            new Portfolio.Purchase("e", "ethereum", 3, 7, "2024-02-21", 24));
        List<Portfolio.BalanceOperation> fees = Collections.singletonList(
            new Portfolio.BalanceOperation("fee", "bitcoin", "fee", -.25, "2024-02-22", ""));
        Map<String, Map<String, Double>> quotes = new HashMap<>();
        Map<String, Double> bitcoin = new HashMap<>();
        bitcoin.put("2021-10-30", 12d);
        bitcoin.put("2024-02-21", 20d);
        bitcoin.put("2024-02-22", 21d);
        quotes.put("bitcoin", bitcoin);
        quotes.put("ethereum", Collections.singletonMap("2024-02-22", 10d));

        TreeMap<String, PerformanceSeries.Point> all = days(build(ledger, fees, quotes, "2024-02-23", null));
        assertEquals("2021-10-30", all.firstKey());
        assertEquals(24, all.get("2021-10-30").value, CENT);
        assertEquals(22, all.get("2021-10-30").invested, CENT);
        // More than a week without a bitcoin quote: no value rather than a stale one.
        assertNull(all.get("2024-02-20").value);
        assertEquals(Collections.singletonList("bitcoin"), all.get("2024-02-20").excluded);
        // Ethereum has no quote on its purchase day: the day shows bitcoin only and says so.
        assertEquals(40, all.get("2024-02-21").value, CENT);
        assertEquals(22, all.get("2024-02-21").invested, CENT);
        assertEquals(Collections.singletonList("ethereum"), all.get("2024-02-21").excluded);
        // 1.75 BTC · 21 + 3 ETH · 10 after the 0.25 BTC fee.
        assertEquals(66.75, all.get("2024-02-22").value, CENT);
        assertEquals(46, all.get("2024-02-22").invested, CENT);
        assertEquals(Collections.emptyList(), all.get("2024-02-22").excluded);

        TreeMap<String, PerformanceSeries.Point> eth = days(build(ledger, fees, quotes, "2024-02-23", "ethereum"));
        assertEquals(2, eth.size());
        PerformanceSeries.Point last = eth.lastEntry().getValue();
        assertEquals(3, last.quantity, 0);
        assertEquals(7, last.average, 0);
        assertEquals(10, last.price, 0);
        assertEquals(30, last.value, CENT);
    }

    @Test public void aPartialDayShowsTheKnownPartAndNamesTheMissingCoin() {
        List<Portfolio.Purchase> buys = List.of(
            new Portfolio.Purchase("first", "bitcoin", 2, 10, "2021-10-30", 20),
            new Portfolio.Purchase("second", "bitcoin", 3, 12, "2024-01-01", 36),
            new Portfolio.Purchase("late", "ethereum", 2, 20, "2026-11-23", 41));
        List<Portfolio.BalanceOperation> changes = List.of(
            new Portfolio.BalanceOperation("adjust", "bitcoin", "adjustment", -1, "2026-11-24", ""));
        Map<String, Map<String, Double>> book = Map.of(
            "bitcoin", Map.of("2021-10-30", 15d, "2026-11-22", 27d, "2026-11-23", 30d, "2026-11-24", 32d),
            "ethereum", Map.of("2026-11-24", 27d));

        TreeMap<String, PerformanceSeries.Point> all = days(build(buys, changes, book, "2026-11-25", null));
        assertEquals("2021-10-30", all.firstKey());
        assertEquals(30, all.get("2021-10-30").value, CENT);
        assertEquals(135, all.get("2026-11-22").value, CENT);
        // Ethereum bought without a quote that day: 5 BTC · 30 is shown, ethereum is named.
        PerformanceSeries.Point partial = all.get("2026-11-23");
        assertEquals(150, partial.value, CENT);
        assertEquals(56, partial.invested, CENT);
        assertEquals(Collections.singletonList("ethereum"), partial.excluded);
        // 4 BTC · 32 + 2 ETH · 27 after the −1 BTC adjustment.
        assertEquals(182, all.get("2026-11-24").value, CENT);
        assertEquals(97, all.get("2026-11-24").invested, CENT);
    }
}
