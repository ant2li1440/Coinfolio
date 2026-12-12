package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.BackupJson;
import com.coinfolio.portfolio.domain.Deal;
import com.coinfolio.portfolio.domain.Portfolio;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hands the ledger to the local backup ([LocalBackups]) after the Firestore listeners settle.
 * A full snapshot is staged once per confirmed change; a purchase the user saved or deleted is
 * staged as soon as Firestore shows it, even while the rest of the ledger is still unconfirmed.
 */
final class BackupStager {
    /** Where snapshots go; [LocalBackups] in the app. */
    interface Archive {
        /** Stages a full snapshot; [onFailure] runs on a background thread when writing fails. */
        void stage(BackupJson snapshot, Runnable onFailure);

        /** Applies one saved ([purchase]) or deleted (null) purchase to the last staged snapshot. */
        void stagePurchase(Portfolio.Purchase purchase, String id, BackupJson firstSnapshot);
    }

    /** What the stager reads from the activity. */
    interface Host {
        /** The ledger is loaded and its account is still the signed-in one. */
        boolean ready();
        /** The whole ledger is confirmed by the server, not only read from the cache. */
        boolean confirmed();
        List<Portfolio.Purchase> purchases();
        Collection<Portfolio.Asset> assets();
        List<Portfolio.BalanceOperation> operations();
    }

    private final MainTimers timers;
    private final Host host;
    private Archive archive;
    /** Purchases the user saved (or deleted: null) that Firestore has not shown yet. */
    private final Map<String, Portfolio.Purchase> requested = new LinkedHashMap<>();
    private boolean queued;
    private long revision, stagedRevision = -1;
    private final MainTimer afterListeners;

    BackupStager(MainTimers timers, Host host) {
        this.timers = timers;
        this.afterListeners = timers.timer(this::stage);
        this.host = host;
    }

    /** Another account: its archive (null when signed out); queued work and requested edits are dropped. */
    void open(Archive archive) {
        afterListeners.cancel();
        queued = false;
        stagedRevision = -1;
        requested.clear();
        this.archive = archive;
    }

    /** The ledger changed: the next confirmed snapshot is staged again. */
    void changed() {
        revision++;
    }

    /** The user saved [purchase]. */
    void requestSave(Portfolio.Purchase purchase) {
        requested.put(purchase.id, purchase);
    }

    /** The user deleted the purchase [id]. */
    void requestDelete(String id) {
        requested.put(id, null);
    }

    /** Stages after the listeners that are running now; repeated calls make one pass. */
    void queue() {
        if (queued) return;
        queued = true;
        afterListeners.schedule(0);
    }

    private void stage() {
        queued = false;
        if (archive == null || !host.ready()) return;
        boolean confirmedChange = host.confirmed() && stagedRevision != revision;
        if (requested.isEmpty() && !confirmedChange) return;
        BackupJson snapshot = new BackupJson(host.purchases(), host.assets(), host.operations());
        if (!requested.isEmpty()) {
            Map<String, Portfolio.Purchase> seen = new HashMap<>();
            for (Portfolio.Purchase purchase : host.purchases()) seen.put(purchase.id, purchase);
            Iterator<Map.Entry<String, Portfolio.Purchase>> iterator = requested.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, Portfolio.Purchase> edit = iterator.next();
                if (!samePurchase(seen.get(edit.getKey()), edit.getValue())) continue;
                archive.stagePurchase(edit.getValue(), edit.getKey(), snapshot);
                iterator.remove();
            }
        }
        if (confirmedChange) {
            stagedRevision = revision;
            long staged = revision;
            Archive origin = archive;
            archive.stage(snapshot, () -> timers.post(() -> {
                // A failed write is retried with the next pass, unless the account changed meanwhile.
                if (origin == archive && stagedRevision == staged) stagedRevision = -1;
            }));
        }
    }

    /**
     * Whether [a] and [b] hold the same purchase: also made alike, in USD or in the same currency at the same figures
     * (two deals can come to the same USD price and amount).
     */
    static boolean samePurchase(Portfolio.Purchase a, Portfolio.Purchase b) {
        return a == b || a != null && b != null && a.id.equals(b.id) && a.coin.equals(b.coin)
                && a.date.equals(b.date) && a.quantity == b.quantity && a.price == b.price && a.invested == b.invested
                && sameDeal(a.deal, b.deal);
    }

    private static boolean sameDeal(Deal a, Deal b) {
        return a == b || a != null && b != null && a.currency.equals(b.currency) && a.price == b.price
                && a.amount == b.amount && a.usdRate == b.usdRate;
    }
}
