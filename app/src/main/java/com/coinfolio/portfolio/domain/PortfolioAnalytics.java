package com.coinfolio.portfolio.domain;

import com.coinfolio.portfolio.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Valuation and ordering, separate from purchase/balance accounting and price IO. */
public final class PortfolioAnalytics {
    private PortfolioAnalytics() {}

    public static final String SORT_SHARE = "share";
    public static final String SORT_RANK = "rank";
    public static final String METRIC_USD = "usd";
    public static final String METRIC_PERCENT = "percent";

    public static final class Row {
        public final Portfolio.Holding holding;
        public final String coin;
        /** Actual invested cost, independent of current quotes and remaining quantity. */
        public final Double invested;
        public final Double value;
        public final Double profit;
        /** Return on the actual invested cost, not the provider's daily price change. */
        public final Double profitPercent;
        /** Null for every row unless the entire portfolio has a positive known value. */
        public final Double sharePercent;
        /** Null for every row unless the entire invested-cost sum is valid and positive. */
        public final Double investedSharePercent;
        public final Integer marketRank;

        private Row(Portfolio.Holding holding, Double invested, Double value, Double profit,
                    Double profitPercent, Double sharePercent, Double investedSharePercent,
                    Integer marketRank) {
            this.holding = holding;
            this.coin = holding.coin;
            this.invested = invested;
            this.value = value;
            this.profit = profit;
            this.profitPercent = profitPercent;
            this.sharePercent = sharePercent;
            this.investedSharePercent = investedSharePercent;
            this.marketRank = marketRank;
        }
    }

    public static final class Snapshot {
        public final List<Row> rows;
        public final boolean complete;
        public final boolean allocationAvailable;
        public final boolean investedAllocationAvailable;
        /** NaN if the aggregate invested amount cannot be represented as a finite double. */
        public final double invested;
        public final Double totalValue;
        public final Double totalProfit;
        public final List<String> missingQuotes;
        public final List<String> invalidBalances;

        private Snapshot(List<Row> rows, boolean complete, boolean allocationAvailable,
                         boolean investedAllocationAvailable,
                         double invested, Double totalValue, Double totalProfit,
                         List<String> missingQuotes, List<String> invalidBalances) {
            this.rows = Collections.unmodifiableList(new ArrayList<>(rows));
            this.complete = complete;
            this.allocationAvailable = allocationAvailable;
            this.investedAllocationAvailable = investedAllocationAvailable;
            this.invested = invested;
            this.totalValue = totalValue;
            this.totalProfit = totalProfit;
            this.missingQuotes = Collections.unmodifiableList(new ArrayList<>(missingQuotes));
            this.invalidBalances = Collections.unmodifiableList(new ArrayList<>(invalidBalances));
        }
    }

    public static Snapshot calculate(List<Portfolio.Holding> holdings,
                                     Map<String, Double> quotes,
                                     Map<String, Integer> ranks) {
        if (holdings == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_asset_list));
        final Map<String, Double> prices = quotes == null ? Collections.emptyMap() : quotes;
        final Map<String, Integer> positions = ranks == null ? Collections.emptyMap() : ranks;
        final List<Row> knownRows = new ArrayList<>();
        final List<String> missingQuotes = new ArrayList<>();
        final List<String> invalidBalances = new ArrayList<>();
        final SafeSum investedSum = new SafeSum();
        final SafeSum valueSum = new SafeSum();
        boolean complete = true;

        for (Portfolio.Holding holding : holdings) {
            if (holding == null || !Portfolio.validCoinId(holding.coin))
                throw new IllegalArgumentException(UserTexts.get(R.string.invalid_portfolio_asset));
            final boolean validCost = Double.isFinite(holding.cost) && holding.cost >= 0;
            investedSum.add(validCost ? holding.cost : Double.NaN);
            final boolean validBalance = holding.balanceValid && validCost
                && Double.isFinite(holding.quantity) && holding.quantity >= 0;
            final Integer rawRank = positions.get(holding.coin);
            final Integer marketRank = rawRank != null && rawRank > 0 ? rawRank : null;
            Double value = null;
            if (!validBalance) {
                complete = false;
                addUnique(invalidBalances, holding.coin);
            } else if (holding.quantity == 0) {
                // Fees may consume the entire holding: its current value is zero,
                // even if a provider no longer supplies a quote for this asset.
                value = 0.0;
            } else {
                final Double quote = prices.get(holding.coin);
                if (quote == null || !Double.isFinite(quote) || quote <= 0) {
                    complete = false;
                    addUnique(missingQuotes, holding.coin);
                } else {
                    value = finite(holding.quantity * quote);
                    if (value == null) complete = false;
                }
            }
            // Total profit includes what sales already realised; its base is all money put in.
            final Double profit = value == null ? null : finite(value - holding.cost + holding.realized);
            final Double profitPercent = profit == null || !(holding.grossCost > 0)
                ? null : finite((profit / holding.grossCost) * 100);
            if (value != null) valueSum.add(value);
            if (value != null && profit == null) complete = false;
            knownRows.add(new Row(holding, validCost ? holding.cost : null, value, profit,
                profitPercent, null, null, marketRank));
        }

        final double invested = investedSum.value();
        final double total = valueSum.value();
        if (!Double.isFinite(invested) || !Double.isFinite(total)) complete = false;
        final Double totalValue = complete ? total : null;
        double realizedTotal = 0;
        for (Portfolio.Holding holding : holdings) realizedTotal += holding.realized;
        final Double totalProfit = complete ? finite(total - invested + realizedTotal) : null;
        if (complete && totalProfit == null) complete = false;
        final boolean allocationAvailable = complete && total > 0;
        // Cash investment is known even when quotes or net balances are unavailable.
        // Quantity-only fees/corrections must never alter this independent allocation.
        final boolean investedAllocationAvailable = Double.isFinite(invested) && invested > 0;
        final List<Row> rows = new ArrayList<>();
        for (Row row : knownRows) {
            final Double share = allocationAvailable ? (row.value / total) * 100 : null;
            final Double investedShare = investedAllocationAvailable
                ? (row.invested / invested) * 100 : null;
            rows.add(new Row(row.holding, row.invested, row.value, row.profit,
                row.profitPercent, share, investedShare, row.marketRank));
        }
        return new Snapshot(rows, complete, allocationAvailable, investedAllocationAvailable, invested,
            complete ? totalValue : null, complete ? totalProfit : null,
            missingQuotes, invalidBalances);
    }

    /** Returns a sorted copy. Provider market rank and portfolio weight are independent. */
    public static List<Row> sorted(Snapshot snapshot, String mode) {
        if (snapshot == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_portfolio_calculation));
        final List<Row> result = new ArrayList<>(snapshot.rows);
        final Comparator<Row> comparator;
        if (SORT_RANK.equals(mode)) {
            comparator = (a, b) -> {
                if (a.marketRank == null && b.marketRank != null) return 1;
                if (a.marketRank != null && b.marketRank == null) return -1;
                final int rankOrder = a.marketRank == null ? 0 : Integer.compare(a.marketRank, b.marketRank);
                return rankOrder != 0 ? rankOrder : a.coin.compareTo(b.coin);
            };
        } else {
            comparator = (a, b) -> {
                if (a.value == null && b.value != null) return 1;
                if (a.value != null && b.value == null) return -1;
                final int valueOrder = a.value == null ? 0 : Double.compare(b.value, a.value);
                return valueOrder != 0 ? valueOrder : a.coin.compareTo(b.coin);
            };
        }
        result.sort(comparator);
        return Collections.unmodifiableList(result);
    }

    /**
     * Sorts the performance chart independently of portfolio weight and provider rank.
     * Known results descend from gains through zero to losses; unavailable rows go last.
     */
    public static List<Row> sortPerformance(Snapshot snapshot, String metric) {
        if (snapshot == null) throw new IllegalArgumentException(UserTexts.get(R.string.no_portfolio_calculation));
        final boolean byPercent = METRIC_PERCENT.equals(metric);
        final List<Row> result = new ArrayList<>(snapshot.rows);
        result.sort((a, b) -> {
            final Double av = byPercent ? a.profitPercent : a.profit;
            final Double bv = byPercent ? b.profitPercent : b.profit;
            if (av == null && bv != null) return 1;
            if (av != null && bv == null) return -1;
            if (av != null && av.doubleValue() != bv.doubleValue()) return av > bv ? -1 : 1;
            return a.coin.compareTo(b.coin);
        });
        return Collections.unmodifiableList(result);
    }

    private static void addUnique(List<String> values, String value) {
        if (!values.contains(value)) values.add(value);
    }

    private static Double finite(double value) {
        return Double.isFinite(value) ? value : null;
    }

    /** Finite compensated accumulation; overflow is unavailable, never a quoted infinity. */
    private static final class SafeSum {
        private double sum;
        private double correction;
        private boolean invalid;

        public void add(double value) {
            if (invalid) return;
            if (!Double.isFinite(value)) { invalid = true; return; }
            final double next = sum + value;
            if (!Double.isFinite(next)) { invalid = true; return; }
            correction += Math.abs(sum) >= Math.abs(value)
                ? (sum - next) + value : (value - next) + sum;
            if (!Double.isFinite(correction)) { invalid = true; return; }
            sum = next;
        }

        public double value() {
            if (invalid) return Double.NaN;
            final double value = sum + correction;
            return Double.isFinite(value) ? value : Double.NaN;
        }
    }
}
