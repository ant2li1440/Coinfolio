package com.coinfolio.portfolio.domain;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Running per-coin totals of PerformanceSeries, advanced one date at a time. */
final class LedgerReplay {
    /** Cash and trades of the events applied in one step, per coin. */
    static final class Flows {
        public final Map<String, Double> cash = new HashMap<>();
        public final Map<String, Double> bought = new HashMap<>();
        public final Map<String, Double> tradeValue = new HashMap<>();

        public final Map<String, Double> sold = new HashMap<>();
        public final Map<String, Double> saleValue = new HashMap<>();

        /** Quantity-weighted price of today's buys, else of today's sales, or null. */
        public Double tradePrice(String coin) {
            Double quantity = bought.get(coin), value = tradeValue.get(coin);
            if (quantity != null && quantity > 0 && value != null && value > 0) return value / quantity;
            quantity = sold.get(coin); value = saleValue.get(coin);
            return quantity == null || !(quantity > 0) || value == null || !(value > 0) ? null : value / quantity;
        }
    }

    private final List<Portfolio.Purchase> buys;
    private final List<Portfolio.BalanceOperation> changes;
    private final Map<String, CoinTotals> totals = new LinkedHashMap<>();
    private final Map<String, Portfolio.Holding> holdings = new LinkedHashMap<>();
    private int nextBuy, nextChange;
    /** Realised profit of all coins so far, from sales at average cost. */
    public double realized() {
        double sum = 0;
        for (Portfolio.Holding h : holdings.values()) sum += h.realized;
        return sum;
    }

    public LedgerReplay(List<Portfolio.Purchase> buys, List<Portfolio.BalanceOperation> changes) {
        this.buys = buys; this.changes = changes;
    }

    /** Applies every event dated on or before {@code date}, in date order. */
    public Flows advanceThrough(String date) {
        Flows flows = new Flows();
        java.util.Set<String> changed = new java.util.HashSet<>();
        while (true) {
            Portfolio.Purchase p = nextBuy < buys.size() && buys.get(nextBuy).date.compareTo(date) <= 0
                    ? buys.get(nextBuy) : null;
            Portfolio.BalanceOperation o = nextChange < changes.size()
                    && changes.get(nextChange).date.compareTo(date) <= 0 ? changes.get(nextChange) : null;
            if (p == null && o == null) break;
            if (p != null && (o == null || p.date.compareTo(o.date) <= 0)) {   // buys first on a date
                nextBuy++;
                totals.computeIfAbsent(p.coin, k -> new CoinTotals()).add(p);
                flows.cash.merge(p.coin, p.invested, Double::sum);
                flows.bought.merge(p.coin, p.quantity, Double::sum);
                flows.tradeValue.merge(p.coin, p.quantity * p.price, Double::sum);
                changed.add(p.coin);
            } else {
                nextChange++;
                totals.computeIfAbsent(o.coin, k -> new CoinTotals()).add(o);
                if (o.isSale()) {
                    flows.cash.merge(o.coin, -o.proceeds, Double::sum);
                    flows.sold.merge(o.coin, o.soldQuantity(), Double::sum);
                    flows.saleValue.merge(o.coin, o.soldQuantity() * o.price, Double::sum);
                }
                changed.add(o.coin);
            }
        }
        for (String c : changed) holdings.put(c, totals.get(c).holding(c));
        return flows;
    }

    public Iterable<String> coins() { return holdings.keySet(); }
    public Portfolio.Holding holding(String coin) { return holdings.get(coin); }
}
