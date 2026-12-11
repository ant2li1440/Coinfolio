package com.coinfolio.portfolio;

import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The records of the open portfolio as the screens read them: purchases, balance operations,
 * other assets and the coins added by hand, with the holdings and the analytics snapshot worked
 * out from them once and kept until the records or the prices change. Ledger sync fills the lists.
 */
final class OpenLedger {
    interface Host {
        /** The last known price of each coin. */
        Map<String, Double> quotes();
        Map<String, Integer> ranks();
        /** A quantity as the screen shows it, hidden when amounts are hidden. */
        String quantity(double n);
        /** The app's text [id] in the language it shows, with [args] in its places. */
        String text(int id, Object... args);
    }

    final List<Portfolio.Purchase> purchases = new ArrayList<>();
    final List<Portfolio.BalanceOperation> balanceOperations = new ArrayList<>();
    final List<Portfolio.OtherAsset> otherAssets = new ArrayList<>();
    final Map<String, Portfolio.Asset> customAssets = new LinkedHashMap<>();
    private List<Portfolio.Holding> calculatedHoldings;
    PortfolioAnalytics.Snapshot calculatedAnalytics;

    private final Host host;

    OpenLedger(Host host) {
        this.host = host;
    }

    /** The records changed: holdings and analytics are worked out again when next read. */
    void forgetFigures() {
        calculatedHoldings = null;
        calculatedAnalytics = null;
    }

    /** Prices or the number format changed: the analytics are worked out again when next read. */
    void forgetAnalytics() {
        calculatedAnalytics = null;
    }

    private List<Portfolio.Holding> currentHoldings() {
        if (calculatedHoldings == null) calculatedHoldings = Portfolio.holdings(purchases, balanceOperations);
        return calculatedHoldings;
    }

    /** The holding of [coin], or null when it has no records. */
    Portfolio.Holding holding(String coin) {
        for (Portfolio.Holding h : currentHoldings()) if (h.coin.equals(coin)) return h;
        return null;
    }

    /** What [h] is worth now; null when its balance is broken or the coin has no price. */
    Double holdingValue(Portfolio.Holding h) {
        if (!h.balanceValid) return null;
        if (h.quantity == 0) return 0.0;
        Double quote = host.quotes().get(h.coin);
        if (quote == null) return null;
        double value = quote * h.quantity;
        return Double.isFinite(value) ? value : null;
    }

    PortfolioAnalytics.Snapshot analyticsSnapshot() {
        if (calculatedAnalytics == null)
            calculatedAnalytics = PortfolioAnalytics.calculate(currentHoldings(), host.quotes(), host.ranks());
        return calculatedAnalytics;
    }

    /** A repair may improve an existing inconsistent balance, but may not deepen any deficit. */
    void validateBalances(List<Portfolio.Purchase> candidatePurchases,
                          List<Portfolio.BalanceOperation> candidateOperations) {
        Map<String, Portfolio.Holding> before = new HashMap<>();
        for (Portfolio.Holding h : currentHoldings()) before.put(h.coin, h);
        for (Portfolio.Holding h : Portfolio.holdings(candidatePurchases, candidateOperations)) {
            if (h.balanceValid) continue;
            Portfolio.Holding old = before.get(h.coin);
            if (old == null || old.balanceValid || h.quantity < old.quantity)
                throw new IllegalArgumentException(host.text(R.string.not_enough_balance, asset(h.coin).symbol,
                        host.quantity(h.quantity)));
        }
    }

    /** The coin added by hand under [id], or the catalog's. */
    Portfolio.Asset asset(String id) {
        Portfolio.Asset a = customAssets.get(id);
        return a != null ? a : Portfolio.asset(id);
    }

    /** The catalog, then the coins added by hand, then any other coin that has records. */
    List<Portfolio.Asset> allAssets() {
        LinkedHashMap<String, Portfolio.Asset> all = new LinkedHashMap<>();
        for (Portfolio.Asset a : Portfolio.ASSETS) all.put(a.id, a);
        all.putAll(customAssets);
        for (Portfolio.Purchase p : purchases) if (!all.containsKey(p.coin)) all.put(p.coin, Portfolio.asset(p.coin));
        for (Portfolio.BalanceOperation o : balanceOperations)
            if (!all.containsKey(o.coin)) all.put(o.coin, Portfolio.asset(o.coin));
        return new ArrayList<>(all.values());
    }

    /** «BTC, ETH» for the coins [ids]. */
    String symbols(List<String> ids) {
        List<String> names = new ArrayList<>();
        for (String id : ids) names.add(asset(id).symbol);
        return String.join(", ", names);
    }
}
