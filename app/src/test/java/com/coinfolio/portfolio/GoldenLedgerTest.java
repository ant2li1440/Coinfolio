package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * Golden figures for one fixed ledger. Every expected value was worked out by hand with the
 * average-cost method before the code was run; a change to any of them means a change in
 * the money the app shows, so these tests must not be "updated to match".
 *
 * Ledger (USD):
 *   BTC 2024-01-10 buy 0.5 @ 40 000, paid 20 100 (incl. $100 fee)
 *   BTC 2024-03-05 buy 0.25 @ 60 000, paid 15 050
 *   BTC 2024-04-01 fee −0.002 BTC (withdrawal)
 *   BTC 2024-05-01 adjustment +0.001 BTC
 *   BTC 2024-06-01 sale 0.3 @ 70 000, received 20 950 (after $50 fee)
 *   ETH 2024-02-01 buy 4 @ 2 500, paid 10 020
 *   ETH 2024-07-01 income 0.1 @ 3 000 (staking)
 *   SOL 2024-02-15 buy 100 @ 100, paid 10 000
 *   SOL 2024-08-01 sale 100 @ 150, received 15 000 (sold out)
 * Prices now: BTC 80 000, ETH 3 500, SOL 200.
 */
public class GoldenLedgerTest {
    public static final double CENT = 0.005;

    public static List<Portfolio.Purchase> purchases() {
        return Arrays.asList(
            new Portfolio.Purchase("p1", "bitcoin", 0.5, 40000, "2024-01-10", 20100),
            new Portfolio.Purchase("p2", "bitcoin", 0.25, 60000, "2024-03-05", 15050),
            new Portfolio.Purchase("p3", "ethereum", 4, 2500, "2024-02-01", 10020),
            new Portfolio.Purchase("p4", "solana", 100, 100, "2024-02-15", 10000));
    }

    public static List<Portfolio.BalanceOperation> operations() {
        return Arrays.asList(
            new Portfolio.BalanceOperation("f1", "bitcoin", Portfolio.FEE, -0.002, "2024-04-01", "withdrawal"),
            new Portfolio.BalanceOperation("a1", "bitcoin", Portfolio.ADJUSTMENT, 0.001, "2024-05-01", ""),
            Portfolio.BalanceOperation.sale("s1", "bitcoin", 0.3, 70000, 20950, "2024-06-01", ""),
            Portfolio.BalanceOperation.income("i1", "ethereum", 0.1, 3000, 300, "2024-07-01", "staking"),
            Portfolio.BalanceOperation.sale("s2", "solana", 100, 150, 15000, "2024-08-01", ""));
    }

    public static Map<String, Double> prices() {
        Map<String, Double> p = new HashMap<>();
        p.put("bitcoin", 80000.0); p.put("ethereum", 3500.0); p.put("solana", 200.0);
        return p;
    }

    private static Portfolio.Holding holding(String coin) {
        for (Portfolio.Holding h : Portfolio.holdings(purchases(), operations())) if (h.coin.equals(coin)) return h;
        throw new AssertionError("no holding " + coin);
    }

    @Test public void bitcoinAverageCostThroughFeeAdjustmentAndSale() {
        Portfolio.Holding btc = holding("bitcoin");
        assertEquals(0.75, btc.purchasedQuantity, 1e-12);
        assertEquals(0.002, btc.feeQuantity, 1e-12);
        assertEquals(0.001, btc.adjustmentQuantity, 1e-12);
        assertEquals(0.3, btc.soldQuantity, 1e-12);
        assertEquals(0.449, btc.quantity, 1e-12);                     // 0.75 − 0.002 + 0.001 − 0.3
        // Average trade price of the coins bought: (0.5·40 000 + 0.25·60 000) / 0.75.
        assertEquals(46666.67, btc.tradeAverage, CENT);
        // All money ever paid in, including fees.
        assertEquals(35150.00, btc.grossCost, CENT);
        // The sale takes 0.3 / 0.749 of the cost basis: 35 150 · 0.3 / 0.749 = 14 078.77.
        assertEquals(21071.23, btc.cost, CENT);                       // 35 150 − 14 078.77
        assertEquals(6871.23, btc.realized, CENT);                    // 20 950 − 14 078.77
        // Break-even on what is left: 21 071.23 / 0.449.
        assertEquals(46929.24, btc.average, CENT);
    }

    @Test public void incomeAddsCostAndRealisedValue() {
        Portfolio.Holding eth = holding("ethereum");
        assertEquals(4.1, eth.quantity, 1e-12);
        assertEquals(10320.00, eth.cost, CENT);                       // 10 020 paid + 300 received as income
        assertEquals(300.00, eth.realized, CENT);
        assertEquals(10020.00, eth.grossCost, CENT);                  // income is not money paid in
    }

    @Test public void soldOutCoinKeepsItsResult() {
        Portfolio.Holding sol = holding("solana");
        assertEquals(0.0, sol.quantity, 0);
        assertEquals(0.0, sol.cost, CENT);
        assertEquals(5000.00, sol.realized, CENT);                    // 15 000 − 10 000
        assertTrue(Double.isNaN(sol.average));                        // nothing left to break even on
    }

    @Test public void portfolioTotals() {
        PortfolioAnalytics.Snapshot s = PortfolioAnalytics.calculate(
            Portfolio.holdings(purchases(), operations()), prices(), Collections.emptyMap());
        assertTrue(s.complete);
        assertEquals(50270.00, s.totalValue, CENT);                   // 0.449·80 000 + 4.1·3 500 + 0
        assertEquals(31391.23, s.invested, CENT);                     // cost basis still held
        // value − cost + realised = (35 920 − 21 071.23 + 6 871.23) + (14 350 − 10 320 + 300) + 5 000
        assertEquals(31050.00, s.totalProfit, CENT);
        Map<String, PortfolioAnalytics.Row> rows = new LinkedHashMap<>();
        for (PortfolioAnalytics.Row r : s.rows) rows.put(r.coin, r);
        assertEquals(21720.00, rows.get("bitcoin").profit, CENT);     // 35 920 − 35 150 + 20 950
        assertEquals(4330.00, rows.get("ethereum").profit, CENT);
        assertEquals(5000.00, rows.get("solana").profit, CENT);
        assertEquals(0.00, rows.get("solana").value, CENT);
        // Return on all money ever paid into the coin: 21 720 / 35 150.
        assertEquals(61.79, rows.get("bitcoin").profitPercent, CENT);
    }

    @Test public void missingQuoteMakesTheTotalUnknownInsteadOfWrong() {
        Map<String, Double> partial = prices();
        partial.remove("ethereum");
        PortfolioAnalytics.Snapshot s = PortfolioAnalytics.calculate(
            Portfolio.holdings(purchases(), operations()), partial, Collections.emptyMap());
        assertTrue(!s.complete);
        assertNull(s.totalValue);
        assertNull(s.totalProfit);
        assertEquals(Collections.singletonList("ethereum"), s.missingQuotes);
    }

    /**
     * The value/profit history the app draws (PerformanceSeries), day by day. Constant
     * end-of-day prices BTC 50 000, ETH 3 000, SOL 120; "now" is fixed at 2024-08-03 12:00 UTC.
     */
    @Test public void historyByDatesFollowsTheLedger() {
        Map<String, Map<String, Double>> daily = new HashMap<>();
        String[] coins = {"bitcoin", "ethereum", "solana"};
        double[] price = {50000, 3000, 120};
        Map<String, Double> live = new HashMap<>();
        for (int c = 0; c < coins.length; c++) {
            Map<String, Double> days = new HashMap<>();
            for (LocalDate d = LocalDate.of(2024, 1, 1); !d.isAfter(LocalDate.of(2024, 8, 3)); d = d.plusDays(1))
                days.put(d.toString(), price[c]);
            daily.put(coins[c], days);
            live.put(coins[c], price[c]);
        }
        long now = LocalDate.of(2024, 8, 3).toEpochDay() * PerformanceSeries.DAY_MS + 12 * PerformanceSeries.HOUR_MS;
        PerformanceSeries series = PerformanceSeries.build(purchases(), operations(), daily, Collections.emptyMap(), live, now, now, null);
        Map<String, PerformanceSeries.Point> byDate = new HashMap<>();
        for (PerformanceSeries.Point p : series.frame(PerformanceSeries.H_ALL).points)
            if (!p.live) byDate.put(LocalDate.ofEpochDay(Math.floorDiv(p.at, PerformanceSeries.DAY_MS)).toString(), p);
        // Feb 20: 0.5 BTC, 4 ETH, 100 SOL.
        PerformanceSeries.Point feb = byDate.get("2024-02-20");
        assertEquals(25000 + 12000 + 12000, feb.value, CENT);
        assertEquals(20100 + 10020 + 10000, feb.invested, CENT);
        assertEquals(49000 - 40120, feb.profit(), CENT);
        // Jun 1, the day of the BTC sale: 0.449 BTC, 4 ETH, 100 SOL; 6 871.23 realised.
        PerformanceSeries.Point jun = byDate.get("2024-06-01");
        assertEquals(0.449 * 50000 + 12000 + 12000, jun.value, CENT);
        assertEquals(6871.23, jun.realized, CENT);
        // Aug 2: 0.449 BTC, 4.1 ETH, no SOL. Profit by cash: value + proceeds − paid
        // = 34 750 + 35 950 − 55 170 = 15 530.
        PerformanceSeries.Point aug = byDate.get("2024-08-02");
        assertEquals(34750.00, aug.value, CENT);
        assertEquals(31391.23, aug.invested, CENT);
        assertEquals(15530.00, aug.profit(), CENT);
        // The live point "now" uses the same prices: unchanged value.
        PerformanceSeries.Frame all = series.frame(PerformanceSeries.H_ALL);
        assertEquals(34750.00, all.lastValued().value, CENT);
    }
}
