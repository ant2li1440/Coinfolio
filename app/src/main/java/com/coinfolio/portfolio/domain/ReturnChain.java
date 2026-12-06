package com.coinfolio.portfolio.domain;

import com.coinfolio.portfolio.domain.LedgerReplay.Flows;
import com.coinfolio.portfolio.domain.MarketQuotes.Quote;
import com.coinfolio.portfolio.domain.PerformanceSeries.Point;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * Chains time-weighted returns. A step with purchases is split at the purchase: the
 * bought coin's existing units are revalued at the known trade price, other coins at
 * the midpoint of their two valuations; new money then earns only what follows.
 * Coins that start or stop being valued (quote coverage) are left out of that step.
 */
final class ReturnChain {
    private double growth = 1;
    private final Map<String, Double> previousValue = new HashMap<>();
    private final Map<String, Double> previousQuantity = new HashMap<>();

    public Point point(long at, LedgerReplay ledger, Map<String, Quote> quotes, Flows flows, String scope,
                       boolean live) {
        double value = 0, invested = 0, gross = 0, v0 = 0, v1 = 0, middle = 0, flow = 0;
        boolean anyHeld = false, anyValued = false;
        TreeSet<String> excluded = new TreeSet<>(), estimated = new TreeSet<>();
        Map<String, Double> values = new HashMap<>(), quantities = new HashMap<>();
        Double price = null, average = null, quantity = null, cost = null;
        for (String c : ledger.coins()) {
            Portfolio.Holding h = ledger.holding(c);
            Quote q = quotes.get(c);
            if (scope != null) {
                quantity = h.balanceValid ? h.quantity : null;
                average = h.purchasedQuantity > 0 && Double.isFinite(h.tradeAverage) ? h.tradeAverage : null;
                price = q == null ? null : q.price;
                cost = h.cost;
            }
            quantities.put(c, h.balanceValid ? h.quantity : Double.NaN);
            Double coinValue;
            if (!h.balanceValid) coinValue = null;
            else if (h.quantity == 0) coinValue = 0.0;
            else coinValue = q == null ? null : h.quantity * q.price;
            if (coinValue != null && !Double.isFinite(coinValue)) coinValue = null;
            if (h.quantity != 0 || !h.balanceValid) anyHeld = true;
            if (coinValue == null) { excluded.add(c); continue; }
            if (h.quantity != 0) anyValued = true;
            if (q != null && q.estimated && h.quantity != 0) estimated.add(c);
            value += coinValue;
            invested += h.cost;
            gross += h.grossCost;
            values.put(c, coinValue);

            Double before = previousValue.get(c), heldBefore = previousQuantity.get(c);
            boolean wasHeld = heldBefore != null && heldBefore != 0;
            if (before == null && wasHeld) continue;      // just became valued: not a return
            double start = before == null ? 0 : before;
            boolean traded = flows.cash.containsKey(c);
            double net = flows.cash.getOrDefault(c, 0.0);           // buys in, sale proceeds out
            Double tradePrice = flows.tradePrice(c);
            v0 += start;
            v1 += coinValue;
            flow += net;
            if (!wasHeld) continue;                                  // nothing held before the trade
            if (traded) middle += tradePrice != null ? heldBefore * tradePrice : start;
            else middle += (start + coinValue) / 2;
        }
        double r;
        if (flow != 0) {
            // Split at the trade: holdings move to the trade price, then the new money
            // (or what is left after a sale) earns only what follows.
            double before = v0 > 0 ? middle / v0 : 1;
            double after = middle + flow > 0 ? v1 / (middle + flow) : 1;
            r = before * after - 1;
        } else {
            r = v0 > 0 ? v1 / v0 - 1 : 0;
        }
        if (Double.isFinite(r) && r > -1) growth *= 1 + r;
        previousValue.clear(); previousValue.putAll(values);
        previousQuantity.clear(); previousQuantity.putAll(quantities);
        Double shown = anyHeld && !anyValued ? null : Double.valueOf(value);
        if (scope != null && quantity != null && quantity > 0 && price == null) shown = null;
        return new Point(at, shown, invested, gross, ledger.realized(), growth, price, average, quantity, cost,
                Collections.unmodifiableList(new ArrayList<>(excluded)),
                Collections.unmodifiableList(new ArrayList<>(estimated)), live);
    }
}
