package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.Test;

public class SalesTest {
    private static final double EPS = 1e-9;
    private static final long DAY = PerformanceSeries.DAY_MS;

    private static Portfolio.Purchase buy(String id, double qty, double price, String date) {
        return new Portfolio.Purchase(id, "bitcoin", qty, price, date, qty * price);
    }

    private static Portfolio.Holding btc(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> ops) {
        return Portfolio.holdings(buys, ops).get(0);
    }

    @Test public void aSaleTakesTheAverageCostOfTheCoinsSold() {
        Portfolio.Holding h = btc(Arrays.asList(buy("a", 2, 100, "2025-01-01"), buy("b", 2, 200, "2025-01-05")),
                Collections.singletonList(Portfolio.BalanceOperation.sale("s", "bitcoin", 1, 300, 299, "2025-01-10", "")));
        assertEquals(3, h.quantity, EPS);
        assertEquals(450, h.cost, EPS);              // 600 − 1 × 150
        assertEquals(149, h.realized, EPS);          // 299 − 150
        assertEquals(1, h.soldQuantity, EPS);
        assertEquals(600, h.grossCost, EPS);
        assertEquals(150, h.average, EPS);           // break-even of the rest is unchanged
        assertEquals(149 + 3 * 250 - 450, h.totalProfit(750.0), EPS);
    }

    @Test public void eventsAreAppliedInDateOrderWhateverTheListOrder() {
        // The sale happens between the two purchases, so it uses the first price only.
        Portfolio.Holding h = btc(Arrays.asList(buy("late", 2, 200, "2025-02-01"), buy("early", 2, 100, "2025-01-01")),
                Collections.singletonList(Portfolio.BalanceOperation.sale("s", "bitcoin", 1, 150, 150, "2025-01-15", "")));
        assertEquals(50, h.realized, EPS);
        assertEquals(500, h.cost, EPS);
    }

    @Test public void sellingEverythingLeavesOnlyRealisedProfit() {
        Portfolio.Holding h = btc(Collections.singletonList(buy("a", 0.3, 100, "2025-01-01")),
                Collections.singletonList(Portfolio.BalanceOperation.sale("s", "bitcoin", 0.3, 90, 26.5, "2025-01-03", "")));
        assertEquals(0, h.quantity, 0);
        assertEquals(0, h.cost, 0);
        assertEquals(-3.5, h.realized, 1e-9);
        assertTrue(h.balanceValid);
    }

    @Test public void feesRaiseTheAverageCostOfWhatIsSoldLater() {
        Portfolio.Holding h = btc(Collections.singletonList(buy("a", 2, 100, "2025-01-01")), Arrays.asList(
                new Portfolio.BalanceOperation("f", "bitcoin", "fee", -0.5, "2025-01-02", ""),
                Portfolio.BalanceOperation.sale("s", "bitcoin", 1.5, 200, 300, "2025-01-03", "")));
        assertEquals(0, h.quantity, 0);
        assertEquals(100, h.realized, EPS);         // 300 − 200: the fee was part of the cost
    }

    @Test public void saleFieldsAreValidated() {
        try {
            Portfolio.validate(new Portfolio.BalanceOperation("x", "bitcoin", "fee", -1, "2025-01-01", "", 10, 10));
            fail("fee with a price");
        } catch (IllegalArgumentException expected) { /* rejected */ }
        try {
            Portfolio.validate(Portfolio.BalanceOperation.sale("x", "bitcoin", 1, Double.NaN, 10, "2025-01-01", ""));
            fail("sale without price");
        } catch (IllegalArgumentException expected) { /* rejected */ }
        try {
            Portfolio.validate(Portfolio.BalanceOperation.sale("x", "bitcoin", -1, 10, 10, "2025-01-01", ""));
            fail("negative sale");
        } catch (IllegalArgumentException expected) { /* rejected */ }
    }

    @Test public void analyticsAddsRealisedProfitAndUsesAllMoneyAsTheBase() {
        List<Portfolio.Holding> holdings = Portfolio.holdings(
                Collections.singletonList(buy("a", 2, 100, "2025-01-01")),
                Collections.singletonList(Portfolio.BalanceOperation.sale("s", "bitcoin", 1, 150, 150, "2025-01-02", "")));
        PortfolioAnalytics.Snapshot snapshot = PortfolioAnalytics.calculate(holdings,
                Collections.singletonMap("bitcoin", 150.0), Collections.emptyMap());
        assertEquals(100, snapshot.invested, EPS);
        assertEquals(100, snapshot.totalProfit, EPS);    // 50 realised + 50 unrealised
        assertEquals(50, snapshot.rows.get(0).profitPercent, EPS); // of the 200 put in
    }

    @Test public void chartsTreatProceedsAsMoneyOutNotAsALoss() {
        long now = LocalDate.parse("2025-01-05").toEpochDay() * DAY + 12 * 3_600_000L;
        Map<String, Double> prices = new HashMap<>();
        prices.put("2025-01-01", 100.0); prices.put("2025-01-02", 120.0);
        prices.put("2025-01-03", 150.0); prices.put("2025-01-04", 150.0);
        PerformanceSeries s = PerformanceSeries.build(
                Collections.singletonList(buy("a", 1, 100, "2025-01-01")),
                Collections.singletonList(Portfolio.BalanceOperation.sale("s", "bitcoin", 1, 120, 120, "2025-01-02", "")),
                Collections.singletonMap("bitcoin", prices), Collections.emptyMap(),
                Collections.singletonMap("bitcoin", 150.0), now - 60_000, now, null);
        PerformanceSeries.Frame all = s.frame(PerformanceSeries.H_ALL);
        PerformanceSeries.Point sold = all.points.get(1), later = all.points.get(2);
        assertEquals(0, sold.value, 0);
        assertEquals(20, sold.profit(), EPS);
        assertEquals(20, sold.roi(), EPS);
        assertEquals(20, all.twr(sold), 1e-9);
        assertEquals(20, later.profit(), EPS);       // the later price rise no longer counts
        assertEquals(20, all.twr(later), 1e-9);
    }

    @Test public void aPartialSaleAtTheCloseKeepsProfitAndReturnContinuous() {
        long now = LocalDate.parse("2025-01-05").toEpochDay() * DAY + 12 * 3_600_000L;
        Map<String, Double> prices = new HashMap<>();
        prices.put("2025-01-01", 100.0); prices.put("2025-01-02", 110.0);
        prices.put("2025-01-03", 110.0); prices.put("2025-01-04", 121.0);
        PerformanceSeries.Frame all = PerformanceSeries.build(
                Collections.singletonList(buy("a", 2, 100, "2025-01-01")),
                Collections.singletonList(Portfolio.BalanceOperation.sale("s", "bitcoin", 1, 110, 110, "2025-01-03", "")),
                Collections.singletonMap("bitcoin", prices), Collections.emptyMap(),
                Collections.emptyMap(), 0, now, null).frame(PerformanceSeries.H_ALL);
        assertEquals(20, all.points.get(1).profit(), EPS);
        assertEquals(20, all.points.get(2).profit(), EPS);   // sold at the close: nothing changes
        assertEquals(10, all.twr(all.points.get(2)), 1e-9);
        assertEquals(21, all.twr(all.points.get(3)), 1e-9);  // +10% then +10%
        assertEquals(31, all.points.get(3).profit(), EPS);   // 10 realised + 21 on the coin kept
    }

    @Test public void incomeIsProfitAndBecomesTheCostOfTheCoinsReceived() {
        Portfolio.Holding h = btc(Collections.singletonList(buy("a", 1, 100, "2025-01-01")),
                Collections.singletonList(Portfolio.BalanceOperation.income("i", "bitcoin", 0.1, 120, 12, "2025-01-05", "staking")));
        assertEquals(1.1, h.quantity, EPS);
        assertEquals(112, h.cost, EPS);              // 100 paid + 12 received as income
        assertEquals(12, h.realized, EPS);           // the income itself is profit
        assertEquals(100, h.grossCost, EPS);         // no money was put in
        assertEquals(1.1 * 120 - 112 + 12, h.totalProfit(1.1 * 120), EPS);
    }

    @Test public void aSwapRealisesTheGivenCoinAndCarriesTheValueIntoTheNewOne() {
        List<Portfolio.Purchase> buys = Arrays.asList(buy("a", 1, 100, "2025-01-01"),
                new Portfolio.Purchase("swap_x", "ethereum", 10, 15, "2025-01-03", 150));
        List<Portfolio.BalanceOperation> ops = Collections.singletonList(
                Portfolio.BalanceOperation.sale("swap_x", "bitcoin", 1, 150, 150, "2025-01-03", "на ETH"));
        Map<String, Portfolio.Holding> byCoin = new HashMap<>();
        for (Portfolio.Holding h : Portfolio.holdings(buys, ops)) byCoin.put(h.coin, h);
        assertEquals(50, byCoin.get("bitcoin").realized, EPS);   // BTC bought at 100, swapped at 150
        assertEquals(0, byCoin.get("bitcoin").quantity, 0);
        assertEquals(150, byCoin.get("ethereum").cost, EPS);     // ETH carries the swap value
        PortfolioAnalytics.Snapshot s = PortfolioAnalytics.calculate(Portfolio.holdings(buys, ops),
                Collections.singletonMap("ethereum", 15.0), Collections.emptyMap());
        assertEquals(50, s.totalProfit, EPS);                    // nothing lost or created by the swap
    }

    @Test public void incomeNeedsAPositiveQuantityAndPrice() {
        try {
            Portfolio.validate(Portfolio.BalanceOperation.income("x", "bitcoin", -1, 10, 10, "2025-01-01", ""));
            fail("negative income");
        } catch (IllegalArgumentException expected) { /* rejected */ }
    }
}
