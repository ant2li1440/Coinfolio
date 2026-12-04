package com.coinfolio.portfolio;

import android.app.Activity;

import com.coinfolio.portfolio.data.BalanceHistoryStore;
import com.coinfolio.portfolio.data.HistoryQuoteStore;
import com.coinfolio.portfolio.domain.BalanceHistory;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.domain.PortfolioAnalytics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * The balance history kept on the device: one file for the portfolio and one per coin
 * ([BalanceHistoryStore]), read once per account and appended after each fresh quote. Writes and
 * clears run in order on the history disk worker; a damaged file stops recording until the user
 * starts that history again.
 */
final class BalanceRecorder {
    /** What the recorder needs from the activity. */
    interface Host {
        /** The signed-in account; null without one. */
        String uid();
        /** The files of the open portfolio for [uid]. */
        String storeKey(String uid);
        /** True while the account that started a read or write is still the signed-in one. */
        BooleanSupplier session();
        /** The account's local backups (for the intraday observations); null without an account. */
        LocalBackups backups();
        /** Records arrived or were written. */
        void changed();
    }

    /** A coin's history file and what was read from it. The emulator tests set [records]. */
    static final class AssetHistoryState {
        final BalanceHistoryStore store;
        List<BalanceHistory.Record> records;
        String warning, saveError;

        AssetHistoryState(BalanceHistoryStore store) {
            this.store = store;
            records = Collections.emptyList();
        }
    }

    private static final class HistoryWrite {
        final AssetHistoryState asset;
        final BalanceHistoryStore store;
        BalanceHistory.Record record;
        final List<Portfolio.Holding> holdings;
        final String coin;
        BalanceHistoryStore.SaveResult result;

        HistoryWrite(AssetHistoryState asset, BalanceHistoryStore store, BalanceHistory.Record record, String coin) {
            this(asset, store, record, coin, Collections.emptyList());
        }

        HistoryWrite(AssetHistoryState asset, BalanceHistoryStore store, BalanceHistory.Record record,
                     String coin, List<Portfolio.Holding> holdings) {
            this.asset = asset;
            this.store = store;
            this.record = record;
            this.coin = coin;
            this.holdings = holdings;
        }
    }

    private final Activity activity;
    private final Host host;

    // The emulator tests set historyRecords by name.
    private BalanceHistoryStore historyStore;
    private List<BalanceHistory.Record> historyRecords = Collections.emptyList();
    private String historyWarning, historySaveError;
    private final Map<String, AssetHistoryState> assetHistories = new HashMap<>();

    BalanceRecorder(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
    }

    private AppContainer app() {
        return AppContainer.of(activity);
    }

    /** The portfolio's records, oldest first. */
    List<BalanceHistory.Record> records() {
        return historyRecords;
    }

    /** Why the portfolio history stopped recording; null while it records. */
    String warning() {
        return historyWarning;
    }

    /** The portfolio's file; null without an account. */
    BalanceHistoryStore portfolioStore() {
        return historyStore;
    }

    /** Another account or portfolio: nothing of the previous one stays in memory. */
    void reset() {
        assetHistories.clear();
        historyStore = null;
        historyRecords = Collections.emptyList();
        historyWarning = null;
        historySaveError = null;
    }

    /** Reads the portfolio history of [uid] from the device. */
    void open(String uid) {
        historyStore = new BalanceHistoryStore(activity.getApplicationContext(), host.storeKey(uid));
        BalanceHistoryStore store = historyStore;
        BooleanSupplier session = host.session();
        AppContainer app = app();
        app.getHistoryDisk().submit(app.getScope(), store::load, saved -> {
            if (!session.getAsBoolean() || historyStore != store) return;
            historyRecords = saved.records;
            historyWarning = saved.warning;
            if (!saved.records.isEmpty() || saved.warning != null) host.changed();
        });
    }

    /** The coin's history, read from the device the first time it is asked for; null without an account. */
    AssetHistoryState forAsset(String coin) {
        String uid = host.uid();
        if (uid == null || !Portfolio.validCoinId(coin)) return null;
        AssetHistoryState saved = assetHistories.get(coin);
        if (saved == null) {
            saved = new AssetHistoryState(BalanceHistoryStore.forAsset(activity.getApplicationContext(),
                    host.storeKey(uid), coin));
            assetHistories.put(coin, saved);
            final AssetHistoryState state = saved;
            final List<BalanceHistory.Record> initialRecords = state.records;
            BooleanSupplier session = host.session();
            AppContainer app = app();
            app.getHistoryDisk().submit(app.getScope(), state.store::load, loaded -> {
                if (!session.getAsBoolean() || state != assetHistories.get(coin) || state.records != initialRecords)
                    return;
                state.records = loaded.records;
                state.warning = loaded.warning;
                if (!loaded.records.isEmpty() || loaded.warning != null) host.changed();
            });
        }
        return saved;
    }

    /** [saved] is still the coin's history in memory (not replaced by an account switch). */
    boolean current(String coin, AssetHistoryState saved) {
        return assetHistories.get(coin) == saved;
    }

    /**
     * Records the values just priced at [at]: each coin of [requested] whose value checks out
     * against [fresh], and the whole portfolio when [quotesOk] and the snapshot is complete.
     * Capture validated values on the UI thread; the files are written in submission order.
     */
    void save(PortfolioAnalytics.Snapshot snapshot, Map<String, Double> fresh, Set<String> requested, long at,
              boolean quotesOk) {
        List<HistoryWrite> writes = new ArrayList<>();
        for (PortfolioAnalytics.Row row : snapshot.rows) {
            Portfolio.Holding h = row.holding;
            if (!requested.contains(row.coin) || !h.balanceValid || !Double.isFinite(h.quantity)
                    || h.quantity < 0 || !Double.isFinite(h.cost) || h.cost < 0
                    || row.value == null || !Double.isFinite(row.value) || row.value < 0
                    || row.invested == null || Double.compare(h.cost, row.invested) != 0) continue;
            Double quote = fresh.get(row.coin);
            if (h.quantity == 0 ? row.value != 0 : quote == null || quote <= 0
                    || Double.compare(quote * h.quantity, row.value) != 0) continue;
            AssetHistoryState state = forAsset(row.coin);
            if (state != null && state.warning == null) writes.add(new HistoryWrite(state, state.store,
                    new BalanceHistory.Record(at, row.value, row.invested), row.coin, Collections.singletonList(h)));
        }
        if (quotesOk && historyStore != null && historyWarning == null && snapshot.complete
                && snapshot.totalValue != null && Double.isFinite(snapshot.totalValue) && snapshot.totalValue >= 0
                && Double.isFinite(snapshot.invested) && snapshot.invested >= 0) {
            List<Portfolio.Holding> holdings = new ArrayList<>();
            for (PortfolioAnalytics.Row row : snapshot.rows) holdings.add(row.holding);
            writes.add(new HistoryWrite(null, historyStore,
                    new BalanceHistory.Record(at, snapshot.totalValue, snapshot.invested), null, holdings));
        }
        if (!writes.isEmpty()) submit(writes);
    }

    /** Deletes the portfolio history kept in [store], if it is still the open one. */
    void clearPortfolio(BalanceHistoryStore store) {
        if (store != historyStore) return;
        submit(Collections.singletonList(new HistoryWrite(null, store, null, null)));
    }

    /** Deletes the coin's history [saved], if it is still the one in memory. */
    void clearAsset(String coin, AssetHistoryState saved) {
        if (!current(coin, saved)) return;
        submit(Collections.singletonList(new HistoryWrite(saved, saved.store, null, coin)));
    }

    private void submit(List<HistoryWrite> writes) {
        BooleanSupplier session = host.session();
        LocalBackups backups = host.backups();
        String account = backups == null ? null : backups.account;
        AppContainer app = app();
        app.getHistoryDisk().submit(app.getScope(), () -> {
            for (HistoryWrite write : writes) {
                if (write.record != null) {
                    BalanceHistory.Record record = write.record;
                    write.record = new BalanceHistory.Record(record.at, record.totalValue, record.invested,
                            BalanceHistory.composition(write.holdings));
                }
                write.result = write.record == null ? write.store.clear() : write.store.append(write.record);
            }
            if (account != null) try (HistoryQuoteStore store = new HistoryQuoteStore(activity.getApplicationContext(),
                    account)) {
                for (HistoryWrite write : writes) if (write.result.success) {
                    if (write.record == null) store.clearObservations(write.coin);
                    else store.saveObservation(write.coin, write.record);
                }
            } catch (RuntimeException failure) {
                android.util.Log.w("AuroraHistory", "Local intraday recording unavailable", failure);
            }
            return writes;
        }, done -> {
            if (!session.getAsBoolean()) return;
            for (HistoryWrite write : done) {
                BalanceHistoryStore.SaveResult result = write.result;
                if (write.asset == null) {
                    historyRecords = result.records;
                    historySaveError = historyWarning = result.error;
                } else {
                    write.asset.records = result.records;
                    write.asset.saveError = write.asset.warning = result.error;
                }
            }
            host.changed();
        });
    }
}
