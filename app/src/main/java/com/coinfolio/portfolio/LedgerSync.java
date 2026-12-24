package com.coinfolio.portfolio;

import com.coinfolio.portfolio.data.CloudRepository;
import com.coinfolio.portfolio.data.LedgerSection;
import com.coinfolio.portfolio.data.LedgerState;
import com.coinfolio.portfolio.domain.Portfolio;
import com.coinfolio.portfolio.ui.settings.Tone;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The open portfolio's ledger as the screens use it: the records from the cloud ([apply] copies
 * each new [LedgerState] into the shared lists), whether each section is loaded, still from the
 * device cache or waiting to be written, read and write errors, and the sync line built from
 * them. Writes go through [operation], which counts them and reports their errors.
 */
final class LedgerSync {
    /** What the ledger tells the activity. */
    interface Host {
        /** The open portfolio's id; null for the main one. */
        String activeBook();
        /** Switches to the portfolio [id]; null is the main one. */
        void openBook(String id);
        /**
         * The server told which portfolios the account has besides the main one: [ids], archived ones too. By
         * default nobody needs to know.
         */
        default void booksKnown(List<String> ids) {}
        boolean onHome();
        void render();
        /** A redraw that merges with others arriving in the same moment. */
        void requestRender();
        /** Purchases, coins or operations arrived; [contents]: purchases or operations changed. */
        void snapshot(boolean contents, boolean anyChange);
        /** A write starts: the history charts must be calculated anew. */
        void invalidateHistory();
        /** The sync line may read differently now. */
        void statusChanged();
        /** A write finished: the local backup may take a new copy. */
        void written();
        /** True while the account that started a write is still the signed-in one. */
        BooleanSupplier session();
        void toast(String message);
        /** [message], or a neutral one while amounts are hidden. */
        String privateMessage(String message);
        /** The app's text [id] in the language it shows, with [args] in its places. */
        String text(int id, Object... args);
    }

    /** The sync line and its colour. */
    static final class Status {
        final String line;
        final Tone tone;

        Status(String line, Tone tone) {
            this.line = line;
            this.tone = tone;
        }
    }

    private final Host host;
    private final List<Portfolio.Purchase> purchases;
    private final List<Portfolio.BalanceOperation> balanceOperations;
    private final Map<String, Portfolio.Asset> customAssets;
    private final List<Portfolio.OtherAsset> otherAssets;
    private final List<CloudRepository.Book> books;

    // The test fixtures read and set these fields by name.
    private boolean purchasesLoaded, assetsLoaded, operationsLoaded;
    private boolean fromCache = true, assetsFromCache = true, operationsFromCache = true;
    private boolean pendingWrites, assetsPendingWrites, operationsPendingWrites;
    private String purchasesError, assetsError, balanceError;
    private int outstanding;
    private String cloudError;
    private String previousOthers;

    LedgerSync(List<Portfolio.Purchase> purchases, List<Portfolio.BalanceOperation> balanceOperations,
               Map<String, Portfolio.Asset> customAssets, List<Portfolio.OtherAsset> otherAssets,
               List<CloudRepository.Book> books, Host host) {
        this.purchases = purchases;
        this.balanceOperations = balanceOperations;
        this.customAssets = customAssets;
        this.otherAssets = otherAssets;
        this.books = books;
        this.host = host;
    }

    /** Purchases, coins and operations are loaded without errors. */
    boolean ready() {
        return purchasesLoaded && assetsLoaded && operationsLoaded
                && purchasesError == null && assetsError == null && balanceError == null;
    }

    /** Loaded, and the last write did not fail. */
    boolean exportReady() {
        return ready() && cloudError == null;
    }

    /** The server confirmed every section and nothing is waiting to be written. */
    boolean confirmed() {
        return ready() && !fromCache && !assetsFromCache && !operationsFromCache && !pendingWrites
                && !assetsPendingWrites && !operationsPendingWrites && outstanding == 0 && cloudError == null;
    }

    /** Some section has local changes the server has not taken yet. */
    boolean pendingWrites() {
        return pendingWrites || assetsPendingWrites || operationsPendingWrites;
    }

    /** Changes are waiting for the server, or a write is running. */
    boolean saving() {
        return pendingWrites() || outstanding > 0;
    }

    /** A section could not be read. */
    boolean readFailed() {
        return purchasesError != null || assetsError != null || balanceError != null;
    }

    /** A section could not be read or the last write failed. */
    boolean failed() {
        return readFailed() || cloudError != null;
    }

    /** The sync line belongs on screen: an error, a write or loading. */
    boolean needsStatus() {
        return readFailed() || cloudError != null || saving() || !purchasesLoaded || !assetsLoaded || !operationsLoaded;
    }

    /** Another account or portfolio: nothing is loaded yet. */
    void reset() {
        previousOthers = null;
        purchases.clear();
        balanceOperations.clear();
        customAssets.clear();
        purchasesLoaded = false;
        assetsLoaded = false;
        operationsLoaded = false;
        operationsFromCache = true;
        operationsPendingWrites = false;
        balanceError = null;
        purchasesError = null;
        pendingWrites = false;
        fromCache = true;
        assetsFromCache = true;
        assetsPendingWrites = false;
        assetsError = null;
        outstanding = 0;
        cloudError = null;
    }

    /** The sync line; with [hidden] amounts an error says nothing about the data. */
    Status status(boolean hidden) {
        String readError = purchasesError != null ? purchasesError : assetsError != null ? assetsError : balanceError;
        if (readError != null || cloudError != null) return new Status(hidden
                ? host.text(R.string.cloud_error_hidden)
                : host.text(R.string.cloud_error, readError != null ? readError : cloudError), Tone.NEGATIVE);
        if (saving()) return new Status(host.text(R.string.sync_saving), Tone.ACCENT);
        if (!purchasesLoaded || !assetsLoaded || !operationsLoaded)
            return new Status(host.text(R.string.sync_loading), Tone.MUTED);
        if (fromCache || assetsFromCache || operationsFromCache) {
            return new Status(host.text(R.string.sync_connecting), Tone.MUTED);
        }
        return new Status(host.text(R.string.synced), Tone.POSITIVE);
    }

    /** Runs a cloud write with [repository], counting it until it answers and reporting its error. */
    void operation(CloudRepository repository, Consumer<CloudRepository.Completion> action) {
        if (repository == null) return;
        BooleanSupplier session = host.session();
        host.invalidateHistory();
        outstanding++;
        cloudError = null;
        host.statusChanged();
        try {
            action.accept(error -> {
                if (!session.getAsBoolean()) return;
                outstanding = Math.max(0, outstanding - 1);
                if (error != null) {
                    cloudError = error;
                    host.toast(host.privateMessage(host.text(R.string.save_failed, error)));
                }
                host.statusChanged();
                host.written();
            });
        } catch (RuntimeException ex) {
            outstanding = Math.max(0, outstanding - 1);
            cloudError = ex.getMessage();
            host.statusChanged();
            host.toast(host.privateMessage(host.text(R.string.error_is, ex.getMessage())));
        }
    }

    /** Applies a new ledger state the way the cloud callbacks used to, one section at a time. */
    void apply(LedgerState was, LedgerState now) {
        if (now.getBooks() != null && now.getBooks() != was.getBooks()) {
            List<CloudRepository.Book> list = now.getBooks();
            boolean cached = now.getBooksFromCache();
            boolean sameBooks = books.size() == list.size();
            for (int i = 0; sameBooks && i < list.size(); i++)
                sameBooks = books.get(i).id.equals(list.get(i).id) && books.get(i).name.equals(list.get(i).name);
            books.clear();
            books.addAll(list);
            if (!cached) {
                List<String> ids = new ArrayList<>();
                for (CloudRepository.Book b : list) ids.add(b.id);
                host.booksKnown(ids);
            }
            String activeBook = host.activeBook();
            boolean known = activeBook == null;
            for (CloudRepository.Book b : list) if (b.id.equals(activeBook) && !b.archived) known = true;
            // The open portfolio was deleted on another device: return to the main one.
            if (!known && !cached) {
                host.openBook(null);
                return;
            }
            if (host.onHome() && !sameBooks) host.requestRender();
        }
        boolean contents = false, anyChange = false, snapshot = false, errors = false;
        LedgerSection<Portfolio.Purchase> p = now.getPurchases(), wp = was.getPurchases();
        if (p.getRevision() != wp.getRevision()) {
            boolean changed = p.getRows() != wp.getRows();
            if (changed) {
                purchases.clear();
                purchases.addAll(p.getRows());
            }
            fromCache = p.getFromCache();
            pendingWrites = p.getPendingWrites();
            purchasesLoaded = true;
            purchasesError = null;
            snapshot = true;
            contents |= changed;
            anyChange |= changed;
        } else if (p.getError() != null && !p.getError().equals(wp.getError())) {
            purchasesError = p.getError();
            errors = true;
        }
        LedgerSection<Portfolio.Asset> a = now.getAssets(), wa = was.getAssets();
        if (a.getRevision() != wa.getRevision()) {
            boolean changed = a.getRows() != wa.getRows();
            if (changed) {
                customAssets.clear();
                for (Portfolio.Asset asset : a.getRows()) customAssets.put(asset.id, asset);
            }
            assetsFromCache = a.getFromCache();
            assetsPendingWrites = a.getPendingWrites();
            assetsLoaded = true;
            assetsError = null;
            snapshot = true;
            anyChange |= changed;
        } else if (a.getError() != null && !a.getError().equals(wa.getError())) {
            assetsError = a.getError();
            errors = true;
        }
        LedgerSection<Portfolio.BalanceOperation> o = now.getOperations(), wo = was.getOperations();
        if (o.getRevision() != wo.getRevision()) {
            boolean changed = o.getRows() != wo.getRows();
            if (changed) {
                balanceOperations.clear();
                balanceOperations.addAll(o.getRows());
            }
            operationsFromCache = o.getFromCache();
            operationsPendingWrites = o.getPendingWrites();
            operationsLoaded = true;
            balanceError = null;
            snapshot = true;
            contents |= changed;
            anyChange |= changed;
        } else if (o.getError() != null && !o.getError().equals(wo.getError())) {
            balanceError = o.getError();
            errors = true;
        }
        if (now.getOtherAssets() != was.getOtherAssets()) {
            StringBuilder key = new StringBuilder();
            for (Portfolio.OtherAsset other : now.getOtherAssets())
                key.append(other.id).append('|').append(other.name).append('|').append(other.value)
                        .append(other.currency).append(';');
            if (!key.toString().equals(previousOthers)) {  // otherwise metadata only
                previousOthers = key.toString();
                otherAssets.clear();
                otherAssets.addAll(now.getOtherAssets());
                host.requestRender();
            }
        }
        if (snapshot) host.snapshot(contents, anyChange);
        if (errors) host.render();
    }
}
