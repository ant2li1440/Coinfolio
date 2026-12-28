package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.HeldRecords;
import com.coinfolio.portfolio.domain.DisplayLedger;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The records of the open portfolio as the screens read them: purchases, balance operations,
 * other assets and the coins added by hand, with the holdings and the analytics snapshot worked
 * out from them once and kept until the records or the prices change. Ledger sync fills the lists.
 * The holdings and the snapshot come twice: in dollars as stored, for what is saved, exported and
 * checked; and as the pages show them ("shown"), each record at the rate of its day in the display
 * currency (DisplayLedger), the same in dollars.
 *
 * What the pages show counts more than what is stored: the purchases and sales that the histories of
 * the exchanges counted in the portfolio come to (HeldRecords, "held") are counted with the stored
 * records ("counted"). They are worked out on the phone and are no records of the user's: what is
 * saved, exported, checked and edited is the stored records alone.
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
        /** The display currency today: its rate now and the rates of past days known so far. */
        DisplayLedger.Display display();
        /** The ticker a connected wallet shows the coin [id] by; null when none holds it. */
        default String heldTicker(String id) {
            return null;
        }
    }

    final List<Portfolio.Purchase> purchases = new ArrayList<>();
    final List<Portfolio.BalanceOperation> balanceOperations = new ArrayList<>();
    final List<Portfolio.OtherAsset> otherAssets = new ArrayList<>();
    final Map<String, Portfolio.Asset> customAssets = new LinkedHashMap<>();
    private List<Portfolio.Holding> calculatedHoldings;
    PortfolioAnalytics.Snapshot calculatedAnalytics;
    private HeldRecords held = HeldRecords.NONE;
    /** Whether [held] was found countable since the figures were last forgotten. */
    private boolean heldChecked;
    private List<Portfolio.Purchase> countedPurchases;
    private List<Portfolio.BalanceOperation> countedOperations;
    private List<Portfolio.Holding> countedHoldings;
    private PortfolioAnalytics.Snapshot countedAnalytics;
    private DisplayLedger shownStored;
    private DisplayLedger shownLedger;
    private List<Portfolio.Holding> shownHoldings;
    private PortfolioAnalytics.Snapshot shownAnalytics;

    private final Host host;

    OpenLedger(Host host) {
        this.host = host;
    }

    /** The records changed: holdings and analytics are worked out again when next read. */
    void forgetFigures() {
        calculatedHoldings = null;
        calculatedAnalytics = null;
        countedPurchases = null;
        countedOperations = null;
        countedHoldings = null;
        forgetShown();
    }

    /** Prices or the number format changed: the analytics are worked out again when next read. */
    void forgetAnalytics() {
        calculatedAnalytics = null;
        countedAnalytics = null;
        shownAnalytics = null;
    }

    /**
     * The display currency, its rate now or the rates of past days changed: the shown figures are
     * worked out again when next read.
     */
    void forgetShown() {
        heldChecked = false;
        countedAnalytics = null;
        shownStored = null;
        shownLedger = null;
        shownHoldings = null;
        shownAnalytics = null;
    }

    /** What the exchanges counted in the portfolio add to its records. */
    HeldRecords held() {
        checkHeld();
        return held;
    }

    /**
     * The exchanges counted in the portfolio add [next] to its records from now on. False when that is what they
     * added already: the figures are kept then.
     */
    boolean setHeld(HeldRecords next) {
        if (held.same(next)) return false;
        held = next;
        forgetFigures();
        return true;
    }

    /**
     * Leaves out what the exchanges add when it cannot be counted: a record dated after today, the phone's date
     * having gone back since it was worked out. The stored records are then counted alone, as before exchanges
     * added any, until what they add is worked out again.
     */
    private void checkHeld() {
        if (heldChecked) return;
        heldChecked = true;
        if (held.getPurchases().isEmpty() && held.getOperations().isEmpty()) return;
        try {
            Portfolio.holdings(held.getPurchases(), held.getOperations());
        } catch (IllegalArgumentException uncountable) {
            held = HeldRecords.NONE;
            countedPurchases = null;
            countedOperations = null;
            countedHoldings = null;
        }
    }

    /** The purchases the pages count: the stored ones, then those the exchanges add; the stored list when none. */
    List<Portfolio.Purchase> countedPurchases() {
        checkHeld();
        if (held.getPurchases().isEmpty()) return purchases;
        if (countedPurchases == null) {
            countedPurchases = new ArrayList<>(purchases);
            countedPurchases.addAll(held.getPurchases());
        }
        return countedPurchases;
    }

    /** The operations the pages count: the stored ones, then the sales the exchanges add; the stored list if none. */
    List<Portfolio.BalanceOperation> countedOperations() {
        checkHeld();
        if (held.getOperations().isEmpty()) return balanceOperations;
        if (countedOperations == null) {
            countedOperations = new ArrayList<>(balanceOperations);
            countedOperations.addAll(held.getOperations());
        }
        return countedOperations;
    }

    /** Whether the pages have anything to count: a stored record, or one the exchanges add. */
    boolean hasCounted() {
        return !countedPurchases().isEmpty() || !countedOperations().isEmpty();
    }

    /** The first day of anything counted, for the rates of past days; null when nothing is, or no date reads. */
    LocalDate firstDay() {
        return DisplayRates.firstDay(countedPurchases(), countedOperations());
    }

    /** Whether the exchanges add nothing: what is counted is what is stored. */
    private boolean countedAsStored() {
        return countedPurchases() == purchases && countedOperations() == balanceOperations;
    }

    private List<Portfolio.Holding> countedHoldings() {
        if (countedAsStored()) return currentHoldings();
        if (countedHoldings == null) countedHoldings = Portfolio.holdings(countedPurchases(), countedOperations());
        return countedHoldings;
    }

    /**
     * The last known price of each coin counted: the app's own, and for a coin the exchanges' records account for
     * that the app has no price of, what its exchange last told.
     */
    Map<String, Double> countedQuotes() {
        Map<String, Double> own = host.quotes();
        if (held().getQuotes().isEmpty()) return own;
        Map<String, Double> all = new HashMap<>(held.getQuotes());
        all.putAll(own);
        return all;
    }

    /** The analytics of everything counted, in dollars: what is stored and what the exchanges add. */
    PortfolioAnalytics.Snapshot countedSnapshot() {
        if (countedAsStored() && held.getQuotes().isEmpty()) return analyticsSnapshot();
        if (countedAnalytics == null)
            countedAnalytics = PortfolioAnalytics.calculate(countedHoldings(), countedQuotes(), host.ranks());
        return countedAnalytics;
    }

    private List<Portfolio.Holding> currentHoldings() {
        if (calculatedHoldings == null) calculatedHoldings = Portfolio.holdings(purchases, balanceOperations);
        return calculatedHoldings;
    }

    /** The holding of [coin] by the stored records alone, or null when it has none. */
    Portfolio.Holding holding(String coin) {
        for (Portfolio.Holding h : currentHoldings()) if (h.coin.equals(coin)) return h;
        return null;
    }

    /** What [h] is worth now; null when its balance is broken or the coin has no price. */
    Double holdingValue(Portfolio.Holding h) {
        if (!h.balanceValid) return null;
        if (h.quantity == 0) return 0.0;
        Double quote = countedQuotes().get(h.coin);
        if (quote == null) return null;
        double value = quote * h.quantity;
        return Double.isFinite(value) ? value : null;
    }

    /** The analytics of the stored records alone, in dollars. */
    PortfolioAnalytics.Snapshot analyticsSnapshot() {
        if (calculatedAnalytics == null)
            calculatedAnalytics = PortfolioAnalytics.calculate(currentHoldings(), host.quotes(), host.ranks());
        return calculatedAnalytics;
    }

    /**
     * Everything counted as the pages count it: the stored records and what the exchanges add, each at the rate
     * of its day; the same lists in dollars or without today's rate.
     */
    DisplayLedger shownLedger() {
        if (shownLedger == null)
            shownLedger = DisplayLedger.of(countedPurchases(), countedOperations(), host.display());
        return shownLedger;
    }

    /**
     * The stored records alone as the pages count them, each in the place it has in the stored lists: what the
     * lists of the user's own records show.
     */
    DisplayLedger shownStoredLedger() {
        if (countedAsStored()) return shownLedger();
        if (shownStored == null) shownStored = DisplayLedger.of(purchases, balanceOperations, host.display());
        return shownStored;
    }

    /** Whether the pages count the records as they are in dollars (the display is dollars, or has no rate today). */
    private boolean shownAsCounted() {
        DisplayLedger shown = shownLedger();
        return shown.purchases == countedPurchases() && shown.operations == countedOperations();
    }

    private List<Portfolio.Holding> shownHoldings() {
        if (shownAsCounted()) return countedHoldings();
        if (shownHoldings == null) {
            DisplayLedger shown = shownLedger();
            shownHoldings = Portfolio.holdings(shown.purchases, shown.operations);
        }
        return shownHoldings;
    }

    /** How many records the pages count at today's rate, as the rate of their day is not known (DisplayLedger). */
    int shownAtTodaysRate() {
        return shownLedger().atTodaysRate;
    }

    /** The holding of [coin] as the pages show it, with what the exchanges add; null when nothing is counted of it. */
    Portfolio.Holding shownHolding(String coin) {
        for (Portfolio.Holding h : shownHoldings()) if (h.coin.equals(coin)) return h;
        return null;
    }

    /**
     * The analytics as the pages show them: everything counted, each record at the rate of its day in the display
     * currency.
     */
    PortfolioAnalytics.Snapshot shownSnapshot() {
        if (shownAsCounted()) return countedSnapshot();
        if (shownAnalytics == null)
            shownAnalytics = PortfolioAnalytics.calculate(shownHoldings(), countedQuotes(), host.ranks());
        return shownAnalytics;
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

    /**
     * The coin added by hand under [id], or the catalog's; one that only a connected wallet holds is named by its
     * ticker there.
     */
    Portfolio.Asset asset(String id) {
        Portfolio.Asset a = customAssets.get(id);
        if (a != null) return a;
        String ticker = Portfolio.listed(id) != null ? null : host.heldTicker(id);
        return ticker == null ? Portfolio.asset(id)
                : new Portfolio.Asset(id, ticker, ticker, PortfolioRows.firstLetter(ticker));
    }

    /**
     * The coins the user keeps: those added by hand, then the others that have records. An exchange's ticker is
     * such a coin before it is any other of the same symbol (Tickers).
     */
    List<Portfolio.Asset> ownAssets() {
        LinkedHashMap<String, Portfolio.Asset> own = new LinkedHashMap<>(customAssets);
        for (Portfolio.Purchase p : purchases) if (!own.containsKey(p.coin)) own.put(p.coin, asset(p.coin));
        for (Portfolio.BalanceOperation o : balanceOperations)
            if (!own.containsKey(o.coin)) own.put(o.coin, asset(o.coin));
        return new ArrayList<>(own.values());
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
