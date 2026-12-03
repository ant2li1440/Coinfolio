package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Standalone analytics checks requiring only a JDK, without Android/Firebase IO. */
public final class PortfolioAnalyticsSmoke {
    private static int checks;
    private static void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
    private static void equal(double expected, double actual, String label) {
        checks++;
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1e-8)
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
    }
    private static Portfolio.Purchase purchase(String id, String coin, double quantity,
                                                double price, double invested) {
        return new Portfolio.Purchase(id, coin, quantity, price, "2025-01-01", invested);
    }
    private static Portfolio.BalanceOperation operation(String id, String coin, String type,
                                                        double quantity) {
        return new Portfolio.BalanceOperation(id, coin, type, quantity, "2025-01-01", "");
    }
    private static Map<String, Double> quotes(Object... entries) {
        final Map<String, Double> result = new HashMap<>();
        for (int i = 0; i < entries.length; i += 2)
            result.put((String) entries[i], ((Number) entries[i + 1]).doubleValue());
        return result;
    }
    private static Map<String, Integer> ranks(Object... entries) {
        final Map<String, Integer> result = new HashMap<>();
        for (int i = 0; i < entries.length; i += 2)
            result.put((String) entries[i], ((Number) entries[i + 1]).intValue());
        return result;
    }
    private static List<String> coins(List<PortfolioAnalytics.Row> rows) {
        final List<String> result = new ArrayList<>();
        for (PortfolioAnalytics.Row row : rows) result.add(row.coin);
        return result;
    }
    /** Runs every check below as one JUnit test (these checks were written as a main program). */
    @org.junit.Test public void allChecks() throws Exception { main(new String[0]); }

    public static void main(String[] args) {
        sampleAndGrowth();
        feesAndCorrections();
        emptyZeroAndFree();
        partialAndInvalidBalances();
        overflowAndSorting();
        immutableSnapshotAndInputs();
        investmentAllocation();
        performanceOrdering();
        System.out.println("PASS: " + checks + " analytics checks (investment/current allocations, actual growth, independent performance ordering, partial quotes, fees, zero balances, overflow, immutability)");
    }

    private static void sampleAndGrowth() {
        final List<Portfolio.Holding> holdings = Portfolio.holdings(Arrays.asList(
            purchase("btc-1", "bitcoin", 0.012, 60000, 728),
            purchase("btc-2", "bitcoin", 0.008, 65000, 525),
            purchase("eth", "ethereum", 0.35, 3000, 1060),
            purchase("ton-1", "the-open-network", 20, 5, 103),
            purchase("ton-2", "the-open-network", 30, 4, 122)));
        final PortfolioAnalytics.Snapshot snapshot = PortfolioAnalytics.calculate(holdings,
            quotes("bitcoin", 68000, "ethereum", 2700, "the-open-network", 4.8),
            ranks("bitcoin", 1, "ethereum", 2, "the-open-network", 20));
        check(snapshot.complete && snapshot.allocationAvailable, "complete sample has allocation");
        equal(2538, snapshot.invested, "sample actual invested");
        equal(2545, snapshot.totalValue, "sample total current value");
        equal(7, snapshot.totalProfit, "sample total profit");
        double shares = 0;
        for (PortfolioAnalytics.Row row : snapshot.rows) shares += row.sharePercent;
        equal(100, shares, "full allocation sums to 100 percent");
        final PortfolioAnalytics.Row btc = snapshot.rows.get(0), eth = snapshot.rows.get(1), ton = snapshot.rows.get(2);
        equal(107, btc.profit, "BTC profit uses actual amounts with costs");
        equal(107.0 / 1253 * 100, btc.profitPercent, "BTC return uses invested amount");
        equal(-115, eth.profit, "ETH loss");
        equal(-115.0 / 1060 * 100, eth.profitPercent, "ETH loss percent");
        equal(15, ton.profit, "TON gain");
        equal(1360.0 / 2545 * 100, btc.sharePercent, "BTC allocation uses current value");
        check(btc.marketRank == 1 && ton.marketRank == 20, "rank independent of allocation");
        check(snapshot.missingQuotes.isEmpty() && snapshot.invalidBalances.isEmpty(), "complete sample has no data gaps");
    }

    private static void feesAndCorrections() {
        final List<Portfolio.Purchase> purchases = Arrays.asList(
            purchase("dydx-1", "dydx-chain", 6.2, 3.1, 20),
            purchase("dydx-2", "dydx-chain", 12, 2.7, 33));
        final List<Portfolio.Holding> holdings = Portfolio.holdings(purchases,
            Collections.singletonList(operation("fee", "dydx-chain", "fee", -1.5)));
        final PortfolioAnalytics.Row fee = PortfolioAnalytics.calculate(holdings,
            quotes("dydx-chain", 2.5), Collections.emptyMap()).rows.get(0);
        equal(16.7, fee.holding.quantity, "DYDX current net after fee");
        equal(41.75, fee.value, "fee-adjusted current value");
        equal(-11.25, fee.profit, "DYDX profit preserves sunk invested cost");
        equal(-11.25 / 53 * 100, fee.profitPercent, "DYDX return includes quantity fee impact");
        equal(53, fee.holding.cost, "DYDX invested unchanged");
        final PortfolioAnalytics.Row adjusted = PortfolioAnalytics.calculate(
            Portfolio.holdings(purchases, Collections.singletonList(operation("adjust", "dydx-chain", "adjustment", 1.8))),
            quotes("dydx-chain", 2.5), Collections.emptyMap()).rows.get(0);
        equal(20, adjusted.holding.quantity, "positive correction changes quantity only");
        equal(53, adjusted.holding.cost, "positive correction leaves cost unchanged");
        equal(50, adjusted.value, "positive correction affects current value");
        equal(-3, adjusted.profit, "correction return still uses original invested amount");
        check(fee.marketRank == null, "missing rank does not block priced rows");
    }

    private static void emptyZeroAndFree() {
        final PortfolioAnalytics.Snapshot empty = PortfolioAnalytics.calculate(Collections.emptyList(), null, null);
        check(empty.complete && !empty.allocationAvailable && empty.rows.isEmpty(), "empty is valued but has no allocation");
        equal(0, empty.invested, "empty invested");
        equal(0, empty.totalValue, "empty current value");
        equal(0, empty.totalProfit, "empty profit");
        final PortfolioAnalytics.Snapshot consumed = PortfolioAnalytics.calculate(Portfolio.holdings(
            Collections.singletonList(purchase("bought", "bitcoin", 2, 50, 100)),
            Collections.singletonList(operation("full-fee", "bitcoin", "fee", -2))),
            Collections.emptyMap(), Collections.emptyMap());
        final PortfolioAnalytics.Row zero = consumed.rows.get(0);
        check(consumed.complete && !consumed.allocationAvailable, "zero quantity needs no quote and has no allocation");
        equal(0, zero.value, "consumed quantity current value is zero");
        equal(-100, zero.profit, "consumed quantity retains sunk loss");
        equal(-100, zero.profitPercent, "consumed holding is minus 100 percent");
        equal(100, consumed.invested, "consumed holding invested preserved");
        check(zero.sharePercent == null && consumed.missingQuotes.isEmpty(), "zero value does not fabricate share or missing quote");
        final PortfolioAnalytics.Snapshot free = PortfolioAnalytics.calculate(Portfolio.holdings(
            Collections.singletonList(purchase("free", "bitcoin", 2, 10, 0))), quotes("bitcoin", 10), null);
        equal(20, free.rows.get(0).value, "zero-cost holding value");
        equal(20, free.rows.get(0).profit, "zero-cost holding profit");
        check(free.rows.get(0).profitPercent == null, "zero-cost return percent is unavailable rather than infinity");
        equal(100, free.rows.get(0).sharePercent, "zero-cost position still has correct allocation");
    }

    private static void partialAndInvalidBalances() {
        final List<Portfolio.Holding> holdings = Portfolio.holdings(Arrays.asList(
            purchase("btc", "bitcoin", 1, 100, 100),
            purchase("eth", "ethereum", 2, 30, 70)));
        final PortfolioAnalytics.Snapshot partial = PortfolioAnalytics.calculate(holdings,
            quotes("bitcoin", 110), ranks("ethereum", 2));
        check(!partial.complete && !partial.allocationAvailable, "one missing price blocks full allocation");
        check(partial.totalValue == null && partial.totalProfit == null, "partial portfolio totals are unavailable");
        equal(170, partial.invested, "partial actual invested remains known");
        equal(10, partial.rows.get(0).profit, "known row profit stays independent of another missing coin");
        equal(10, partial.rows.get(0).profitPercent, "known row percent remains available");
        check(partial.rows.get(1).value == null && partial.rows.get(1).profit == null, "missing quote row cannot invent value or profit");
        check(partial.rows.get(1).marketRank == 2, "rank stays known without a quote");
        check(partial.rows.stream().allMatch(row -> row.sharePercent == null), "no known-subset 100 percent allocation");
        check(partial.missingQuotes.equals(Collections.singletonList("ethereum")), "missing quote IDs are reported");
        for (double bad : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            final PortfolioAnalytics.Snapshot missing = PortfolioAnalytics.calculate(holdings,
                quotes("bitcoin", 110, "ethereum", bad), null);
            check(!missing.complete && missing.missingQuotes.contains("ethereum"), "non-positive/non-finite quote is unavailable");
        }
        final PortfolioAnalytics.Snapshot invalid = PortfolioAnalytics.calculate(Portfolio.holdings(
            Collections.singletonList(purchase("btc", "bitcoin", 1, 100, 100)),
            Collections.singletonList(operation("overdraw", "bitcoin", "fee", -2))),
            quotes("bitcoin", 110), ranks("bitcoin", 1));
        check(!invalid.complete && !invalid.allocationAvailable, "negative net blocks portfolio totals and allocation");
        check(invalid.invalidBalances.equals(Collections.singletonList("bitcoin")), "overdraw coin is explicitly reported");
        check(invalid.rows.get(0).value == null && invalid.rows.get(0).profit == null, "negative quantity cannot fabricate negative market value");
        equal(100, invalid.invested, "invalid net still preserves invested amount");
    }

    private static void overflowAndSorting() {
        final PortfolioAnalytics.Snapshot overflow = PortfolioAnalytics.calculate(
            Collections.singletonList(new Portfolio.Holding("overflow", 2, 1, 1)),
            quotes("overflow", Double.MAX_VALUE), null);
        check(!overflow.complete && !overflow.allocationAvailable && overflow.totalValue == null,
            "multiplication overflow cannot become portfolio value");
        check(overflow.rows.get(0).value == null && overflow.rows.get(0).profitPercent == null,
            "overflow row cannot expose infinity");
        final PortfolioAnalytics.Snapshot sumOverflow = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("first", 1, Double.MAX_VALUE, 0),
            new Portfolio.Holding("second", 1, Double.MAX_VALUE, 0)), quotes("first", 1, "second", 1), null);
        check(!sumOverflow.complete && Double.isNaN(sumOverflow.invested), "aggregate investment overflow is NaN rather than infinity");
        check(sumOverflow.totalProfit == null && sumOverflow.rows.get(0).sharePercent == null, "overflow invalidates full return/allocation");
        final PortfolioAnalytics.Snapshot valueOverflow = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("first", 1, 1), new Portfolio.Holding("second", 1, 1)),
            quotes("first", Double.MAX_VALUE, "second", Double.MAX_VALUE), null);
        check(!valueOverflow.complete && valueOverflow.totalValue == null,
            "aggregate market value overflow invalidates portfolio totals");
        check(valueOverflow.rows.get(0).value != null && valueOverflow.rows.get(1).value != null,
            "finite individual row values survive aggregate overflow");
        check(valueOverflow.rows.stream().allMatch(row -> row.sharePercent == null),
            "aggregate value overflow suppresses every allocation share");
        final PortfolioAnalytics.Snapshot rows = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("zeta", 1, 1), new Portfolio.Holding("alpha", 1, 1),
            new Portfolio.Holding("missing", 1, 1), new Portfolio.Holding("unknown-rank", 1, 1)),
            quotes("zeta", 20, "alpha", 20, "unknown-rank", 20),
            ranks("zeta", 3, "alpha", 2, "missing", 1, "unknown-rank", 0));
        check(coins(PortfolioAnalytics.sorted(rows, PortfolioAnalytics.SORT_SHARE)).equals(
            Arrays.asList("alpha", "unknown-rank", "zeta", "missing")), "share ordering uses values descending and raw ID tie breaks");
        check(coins(PortfolioAnalytics.sorted(rows, PortfolioAnalytics.SORT_RANK)).equals(
            Arrays.asList("missing", "alpha", "zeta", "unknown-rank")), "rank ordering is ascending with unknown last independent of price");
        check(rows.rows.get(3).marketRank == null, "rank zero is unknown");
        final PortfolioAnalytics.Snapshot rankTie = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("zeta", 1, 1), new Portfolio.Holding("alpha", 1, 1)),
            quotes("zeta", 10, "alpha", 20), ranks("zeta", 2, "alpha", 2));
        check(coins(PortfolioAnalytics.sorted(rankTie, PortfolioAnalytics.SORT_RANK)).equals(
            Arrays.asList("alpha", "zeta")), "rank tie breaks by coin ID rather than value");
    }

    private static void immutableSnapshotAndInputs() {
        final List<Portfolio.Holding> holdings = new ArrayList<>(Arrays.asList(
            new Portfolio.Holding("zeta", 1, 10), new Portfolio.Holding("alpha", 2, 20)));
        final Map<String, Double> quotes = quotes("zeta", 20, "alpha", 15);
        final Map<String, Integer> ranks = ranks("zeta", 2, "alpha", 1);
        final Map<String, Double> beforeQuotes = new HashMap<>(quotes);
        final Map<String, Integer> beforeRanks = new HashMap<>(ranks);
        final Portfolio.Holding first = holdings.get(0);
        final PortfolioAnalytics.Snapshot snapshot = PortfolioAnalytics.calculate(holdings, quotes, ranks);
        final List<PortfolioAnalytics.Row> sorted = PortfolioAnalytics.sorted(snapshot, PortfolioAnalytics.SORT_RANK);
        check(holdings.get(0) == first && snapshot.rows.get(0).holding == first, "input order/references are unchanged");
        check(quotes.equals(beforeQuotes) && ranks.equals(beforeRanks), "input quote/rank maps are unchanged");
        check(sorted.get(0).coin.equals("alpha") && snapshot.rows.get(0).coin.equals("zeta"), "sorting returns a copy");
        holdings.clear(); quotes.clear(); ranks.clear();
        check(snapshot.rows.size() == 2 && snapshot.rows.get(0).marketRank == 2, "snapshot survives later input collection changes");
        try { snapshot.rows.clear(); throw new AssertionError("snapshot rows mutable"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { snapshot.missingQuotes.add("bad"); throw new AssertionError("snapshot quote IDs mutable"); }
        catch (UnsupportedOperationException expected) { checks++; }
        try { snapshot.invalidBalances.add("bad"); throw new AssertionError("snapshot invalid IDs mutable"); }
        catch (UnsupportedOperationException expected) { checks++; }
    }

    private static void investmentAllocation() {
        final List<Portfolio.Holding> holdings = Arrays.asList(
            new Portfolio.Holding("large-investment", 1, 90),
            new Portfolio.Holding("large-value", 1, 10));
        final PortfolioAnalytics.Snapshot snapshot = PortfolioAnalytics.calculate(holdings,
            quotes("large-investment", 10, "large-value", 90), null);
        check(snapshot.investedAllocationAvailable && snapshot.allocationAvailable,
            "valid invested and market allocations both available");
        equal(90, snapshot.rows.get(0).invested, "row exposes actual investment");
        equal(10, snapshot.rows.get(1).invested, "second row investment");
        equal(90, snapshot.rows.get(0).investedSharePercent, "invested share differs from value share");
        equal(10, snapshot.rows.get(0).sharePercent, "current value share retains old meaning");
        equal(10, snapshot.rows.get(1).investedSharePercent, "second investment share");
        equal(90, snapshot.rows.get(1).sharePercent, "second current value share");
        final PortfolioAnalytics.Snapshot missing = PortfolioAnalytics.calculate(holdings,
            Collections.emptyMap(), null);
        check(!missing.complete && !missing.allocationAvailable && missing.investedAllocationAvailable,
            "missing all quotes still allows complete known-investment pie");
        for (int i = 0; i < snapshot.rows.size(); i++) {
            equal(snapshot.rows.get(i).investedSharePercent, missing.rows.get(i).investedSharePercent,
                "quotes do not affect invested shares");
            check(missing.rows.get(i).sharePercent == null, "current share still unavailable with missing quote");
        }
        final List<Portfolio.Purchase> purchases = Arrays.asList(
            purchase("btc", "bitcoin", 10, 2, 23), purchase("eth", "ethereum", 2, 5, 11));
        final Map<String, Double> prices = quotes("bitcoin", 3, "ethereum", 10);
        final PortfolioAnalytics.Snapshot before = PortfolioAnalytics.calculate(Portfolio.holdings(purchases), prices, null);
        final PortfolioAnalytics.Snapshot after = PortfolioAnalytics.calculate(Portfolio.holdings(purchases,
            Collections.singletonList(operation("fee", "bitcoin", "fee", -2))), prices, null);
        check(before.rows.get(0).sharePercent.doubleValue() != after.rows.get(0).sharePercent.doubleValue(),
            "quantity fee changes current allocation");
        equal(before.rows.get(0).investedSharePercent, after.rows.get(0).investedSharePercent,
            "quantity fee does not change invested allocation");
        equal(34, after.invested, "quantity fee keeps aggregate invested amount");
        final PortfolioAnalytics.Snapshot invalid = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("overdrawn", 1, 25, 1, 2, 0),
            new Portfolio.Holding("exhausted", 0, 75, 0)), Collections.emptyMap(), null);
        check(!invalid.complete && invalid.investedAllocationAvailable,
            "invalid and zero quantities do not erase known invested cash");
        equal(25, invalid.rows.get(0).investedSharePercent, "overdrawn holding keeps invested share");
        equal(75, invalid.rows.get(1).investedSharePercent, "exhausted holding keeps sunk investment share");
        check(invalid.rows.stream().allMatch(row -> row.sharePercent == null),
            "invalid net continues to suppress current allocation for every row");
        final PortfolioAnalytics.Snapshot empty = PortfolioAnalytics.calculate(Collections.emptyList(), null, null);
        check(!empty.investedAllocationAvailable, "empty has no invested pie");
        final PortfolioAnalytics.Snapshot zero = PortfolioAnalytics.calculate(Collections.singletonList(
            new Portfolio.Holding("gift", 1, 0)), quotes("gift", 10), null);
        check(zero.allocationAvailable && !zero.investedAllocationAvailable,
            "zero-cost gift can have market allocation but no invested allocation");
        equal(0, zero.rows.get(0).invested, "zero invested amount remains known");
        check(zero.rows.get(0).investedSharePercent == null, "zero total cost does not invent 100 percent invested share");
        final PortfolioAnalytics.Snapshot mixed = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("gift", 1, 0), new Portfolio.Holding("paid", 1, 10)), null, null);
        equal(0, mixed.rows.get(0).investedSharePercent, "zero-cost row has zero share of a positive invested total");
        equal(100, mixed.rows.get(1).investedSharePercent, "paid row owns all known investment");
        final PortfolioAnalytics.Snapshot overflow = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("first", 1, Double.MAX_VALUE, 0),
            new Portfolio.Holding("second", 1, Double.MAX_VALUE, 0)), null, null);
        check(!overflow.investedAllocationAvailable && Double.isNaN(overflow.invested),
            "overflowing invested total disables the complete investment pie");
        check(overflow.rows.stream().allMatch(row -> row.investedSharePercent == null),
            "no partial investment pie on overflow");
        final PortfolioAnalytics.Snapshot currentOverflow = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("first", 1, 1), new Portfolio.Holding("second", 1, 1)),
            quotes("first", Double.MAX_VALUE, "second", Double.MAX_VALUE), null);
        check(!currentOverflow.complete && currentOverflow.investedAllocationAvailable,
            "current valuation overflow does not hide valid investment amounts");
        equal(50, currentOverflow.rows.get(0).investedSharePercent, "investment pie stays exact when current total overflows");
    }

    private static void performanceOrdering() {
        final List<Portfolio.Holding> holdings = Arrays.asList(
            new Portfolio.Holding("large-profit", 1, 1000),
            new Portfolio.Holding("best-percent", 1, 10),
            new Portfolio.Holding("flat", 1, 500),
            new Portfolio.Holding("small-loss", 1, 11),
            new Portfolio.Holding("large-loss", 1, 100),
            new Portfolio.Holding("unknown", 1, 1));
        final PortfolioAnalytics.Snapshot snapshot = PortfolioAnalytics.calculate(holdings,
            quotes("large-profit", 1100, "best-percent", 20, "flat", 500,
                "small-loss", 10, "large-loss", 90),
            ranks("large-profit", 5, "best-percent", 1, "flat", 9,
                "small-loss", 8, "large-loss", 6, "unknown", 2));
        final List<String> original = coins(snapshot.rows);
        final List<PortfolioAnalytics.Row> usd = PortfolioAnalytics.sortPerformance(snapshot, PortfolioAnalytics.METRIC_USD);
        final List<PortfolioAnalytics.Row> percent = PortfolioAnalytics.sortPerformance(snapshot, PortfolioAnalytics.METRIC_PERCENT);
        check(coins(usd).equals(Arrays.asList("large-profit", "best-percent", "flat", "small-loss", "large-loss", "unknown")),
            "USD performance descends through zero then losses then unknown");
        check(coins(percent).equals(Arrays.asList("best-percent", "large-profit", "flat", "small-loss", "large-loss", "unknown")),
            "percent performance uses independent actual return metric");
        check(!coins(usd).equals(coins(PortfolioAnalytics.sorted(snapshot, PortfolioAnalytics.SORT_SHARE))),
            "performance ordering is independent from current portfolio share ordering");
        check(!coins(usd).equals(coins(PortfolioAnalytics.sorted(snapshot, PortfolioAnalytics.SORT_RANK))),
            "performance ordering is independent from provider market rank ordering");
        check(coins(snapshot.rows).equals(original) && usd != snapshot.rows,
            "performance sorting does not mutate snapshot order");
        try { usd.clear(); throw new AssertionError("performance rows mutable"); }
        catch (UnsupportedOperationException expected) { checks++; }
        final PortfolioAnalytics.Snapshot ties = PortfolioAnalytics.calculate(Arrays.asList(
            new Portfolio.Holding("z-tie", 1, 40), new Portfolio.Holding("a-tie", 1, 40),
            new Portfolio.Holding("gift", 1, 0), new Portfolio.Holding("loss", 1, 2),
            new Portfolio.Holding("flat", 1, 1), new Portfolio.Holding("unknown", 1, 1)),
            quotes("z-tie", 42, "a-tie", 42, "gift", 10, "loss", 1, "flat", 1), null);
        check(coins(PortfolioAnalytics.sortPerformance(ties, PortfolioAnalytics.METRIC_USD)).equals(
            Arrays.asList("gift", "a-tie", "z-tie", "flat", "loss", "unknown")),
            "USD ties resolve by raw coin ID and null profit stays last");
        check(coins(PortfolioAnalytics.sortPerformance(ties, PortfolioAnalytics.METRIC_PERCENT)).equals(
            Arrays.asList("a-tie", "z-tie", "flat", "loss", "gift", "unknown")),
            "undefined zero-cost percent stays after known negative returns");
        check(coins(PortfolioAnalytics.sortPerformance(snapshot, null)).equals(coins(usd)),
            "unspecified metric defaults to USD");
    }

}
