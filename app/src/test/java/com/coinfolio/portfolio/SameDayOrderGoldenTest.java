package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;

import com.coinfolio.portfolio.domain.PerformanceSeries;
import com.coinfolio.portfolio.domain.Portfolio;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * A purchase and a sale of the same coin on the same date: the purchase counts first, so the
 * sale takes its cost at the average that includes that day's purchase. Worked by hand:
 * 1 BTC at 100, then on 5 January 1 BTC at 300 and a sale of 1 BTC for 400. Average cost
 * 200 per coin, so the sale removes 200: realised 200, invested 200 for the coin left.
 * (Sale first would remove 100 and leave realised 300, invested 400.)
 */
public class SameDayOrderGoldenTest {
    private static final long DAY = PerformanceSeries.DAY_MS;
    private static final long NOW = LocalDate.parse("2025-03-01").toEpochDay() * DAY + 12 * 3_600_000L;

    private final List<Portfolio.Purchase> buys = Arrays.asList(
            new Portfolio.Purchase("a", "bitcoin", 1, 100, "2025-01-01", 100),
            new Portfolio.Purchase("b", "bitcoin", 1, 300, "2025-01-05", 300));
    private final List<Portfolio.BalanceOperation> sales = Collections.singletonList(
            new Portfolio.BalanceOperation("s", "bitcoin", Portfolio.SALE, -1, "2025-01-05", "", 400, 400));

    @Test public void theHoldingTakesTheSaleAtTheAverageThatIncludesThatDaysPurchase() {
        Portfolio.Holding holding = Portfolio.holdings(buys, sales).get(0);
        assertEquals(1, holding.quantity, 0);
        assertEquals(200, holding.cost, 0.005);
        assertEquals(200, holding.realized, 0.005);
    }

    @Test public void theSeriesCountsThePurchaseBeforeTheSaleOnThatDay() {
        Map<String, Double> prices = new HashMap<>();
        for (LocalDate d = LocalDate.parse("2024-12-01"); d.isBefore(LocalDate.parse("2025-03-01")); d = d.plusDays(1))
            prices.put(d.toString(), 400.0);
        PerformanceSeries series = PerformanceSeries.build(buys, sales,
                Collections.singletonMap("bitcoin", prices), Collections.emptyMap(),
                Collections.singletonMap("bitcoin", 400.0), NOW - 60_000, NOW, null);
        PerformanceSeries.Frame all = series.frame(PerformanceSeries.H_ALL);
        long endOfFifth = (LocalDate.parse("2025-01-05").toEpochDay() + 1) * DAY - 1;
        PerformanceSeries.Point fifth = null;
        for (PerformanceSeries.Point p : all.points) if (p.at == endOfFifth) fifth = p;
        assertEquals(400, fifth.value, 0.005);
        assertEquals(200, fifth.invested, 0.005);
        assertEquals(200, fifth.realized, 0.005);
        assertEquals(400, fifth.profit(), 0.005);
        PerformanceSeries.Point last = all.points.get(all.points.size() - 1);
        assertEquals(200, last.invested, 0.005);
        assertEquals(200, last.realized, 0.005);
    }
}
