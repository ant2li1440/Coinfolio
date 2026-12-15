package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import static com.coinfolio.portfolio.data.CloudDocuments.*;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * An account-scoped repository. Android Firestore's persistent local cache keeps
 * pending writes across app restarts; completion means the server acknowledged a
 * write, while the observer reports local changes and their pending status first.
 * No writes are submitted without the matching signed-in account.
 */
public final class CloudRepository implements LedgerSource {
    public interface Observer {
        public void onData(List<Portfolio.Purchase> purchases, boolean fromCache, boolean pendingWrites);
        public void onError(String message);
        public default void onAssets(List<Portfolio.Asset> assets, boolean fromCache, boolean pendingWrites) {}
        public default void onAssetsError(String message) { onError(message); }
        public default void onBalanceOperations(
                List<Portfolio.BalanceOperation> operations, boolean fromCache, boolean pendingWrites) {}
        public default void onBalanceOperationsError(String message) { onError(message); }
        public default void onOtherAssets(
                List<Portfolio.OtherAsset> assets, boolean fromCache, boolean pendingWrites) {}
        /** The user's extra portfolios (the main one is implicit and not listed). */
        public default void onBooks(List<Book> books, boolean fromCache) {}
    }

    /** An extra portfolio: its records live under users/{uid}/portfolios/{id}/…. */
    public static final class Book {
        public final String id, name;
        /** Archived portfolios keep all records and can be restored; only the archive deletes for good. */
        public final boolean archived;
        public Book(String id, String name) { this(id, name, false); }
        public Book(String id, String name, boolean archived) {
            this.id = id;
            this.name = name;
            this.archived = archived;
        }
    }

    /** What {@link #readAllBooks} gives: the portfolios' records, or else (null) the error to show. */
    public interface BooksRead {
        public void read(List<com.coinfolio.portfolio.domain.BooksTotal.Book> books, String error);
    }

    public interface Completion {
        /** Null on success. For writes, success means server acknowledgement. */
        public void done(String error);
    }

    private final String uid;
    private final FirebaseAuth auth;
    private final FirebaseFirestore database;
    private final CollectionReference purchases;
    private final CollectionReference assets;
    private final CollectionReference balanceOperations;
    private final CollectionReference otherAssets;
    private final CloudBooks bookWrites;
    private final CloudBookReads bookReads;
    private final CloudListeners listeners;

    public CloudRepository(String uid) {
        this(uid, null, FirebaseAuth.getInstance(), FirebaseFirestore.getInstance());
    }

    /** [book] null is the main portfolio (the original paths, so existing data stays where it is). */
    public CloudRepository(String uid, String book) {
        this(uid, book, FirebaseAuth.getInstance(), FirebaseFirestore.getInstance());
    }

    public CloudRepository(String uid, FirebaseAuth auth, FirebaseFirestore database) {
        this(uid, null, auth, database);
    }

    public CloudRepository(String uid, String book, FirebaseAuth auth, FirebaseFirestore database) {
        if (uid == null || uid.isEmpty() || uid.contains("/")) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_account));
        }
        this.uid = uid;
        this.auth = auth;
        this.database = database;
        if (book != null && !validId(book)) {
            throw new IllegalArgumentException(UserTexts.get(R.string.invalid_portfolio));
        }
        com.google.firebase.firestore.DocumentReference user = database.collection("users").document(uid);
        CollectionReference books = user.collection("portfolios");
        com.google.firebase.firestore.DocumentReference base = book == null ? user : books.document(book);
        purchases = base.collection("purchases");
        assets = base.collection("assets");
        balanceOperations = base.collection("balanceOperations");
        otherAssets = base.collection("otherAssets");
        bookWrites = new CloudBooks(database, books, this::finish);
        bookReads = new CloudBookReads(user, books, this::isSignedIn);
        listeners = new CloudListeners(auth, this::isSignedIn, purchases, assets, balanceOperations, otherAssets,
                books);
    }

    /**
     * Reads, once, the main portfolio and those of [books] that are not archived, for the total of all portfolios;
     * [done] hears back on the main thread.
     */
    public void readAllBooks(List<Book> books, BooksRead done) {
        bookReads.read(books, done);
    }

    public void upsertBook(String id, String name, Completion completion) {
        if (authorize(completion)) bookWrites.upsertBook(id, name, completion);
    }

    /** Moves a portfolio to the archive or back; nothing inside it is touched. */
    public void archiveBook(String id, boolean archived, Completion completion) {
        if (authorize(completion)) bookWrites.archiveBook(id, archived, completion);
    }

    /** Deletes an archived portfolio for good: every record in it, then the portfolio itself. */
    public void deleteBookForever(String id, Completion completion) {
        if (authorize(completion)) bookWrites.deleteBookForever(id, completion);
    }

    /** Follows the portfolio's records, its extra portfolios and other assets; see [CloudListeners]. */
    @Override public void start(Observer observer) {
        listeners.start(observer);
    }

    @Override public void stop() {
        listeners.stop();
    }

    public void upsert(Portfolio.Purchase purchase, Completion completion) {
        if (!authorize(completion)) return;
        try {
            validate(purchase);
            finish(purchases.document(purchase.id).set(fields(purchase)), completion);
        } catch (RuntimeException invalid) {
            done(completion, validationMessage(invalid));
        }
    }

    public void upsertAsset(Portfolio.Asset asset, Completion completion) {
        if (!authorize(completion)) return;
        try {
            Portfolio.validateAsset(asset);
            finish(assets.document(asset.id).set(assetFields(asset)), completion);
        } catch (RuntimeException invalid) {
            done(completion, validationMessage(invalid));
        }
    }

    public void upsertBalanceOperation(Portfolio.BalanceOperation operation, Completion completion) {
        if (!authorize(completion)) return;
        try {
            validate(operation);
            finish(balanceOperations.document(operation.id).set(balanceOperationFields(operation)), completion);
        } catch (RuntimeException invalid) {
            done(completion, validationMessage(invalid));
        }
    }

    public void upsertOtherAsset(Portfolio.OtherAsset asset, Completion completion) {
        if (!authorize(completion)) return;
        try {
            Portfolio.validate(asset);
            finish(otherAssets.document(asset.id).set(otherAssetFields(asset)), completion);
        } catch (RuntimeException invalid) {
            done(completion, validationMessage(invalid));
        }
    }

    public void deleteOtherAsset(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) { done(completion, UserTexts.get(R.string.invalid_asset_id)); return; }
        finish(otherAssets.document(id).delete(), completion);
    }

    public void deleteBalanceOperation(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) {
            done(completion, UserTexts.get(R.string.invalid_operation_id));
            return;
        }
        finish(balanceOperations.document(id).delete(), completion);
    }

    public void delete(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) {
            done(completion, UserTexts.get(R.string.invalid_purchase_id));
            return;
        }
        finish(purchases.document(id).delete(), completion);
    }

    /** Legacy import: purchases are upserted without changing additional assets. */
    public void importPurchases(List<Portfolio.Purchase> imported, Completion completion) {
        importPortfolio(imported, Collections.emptyList(), completion);
    }

    /**
     * Validates the complete file before queuing writes. Existing records absent
     * from the file remain untouched. Up to 200 documents are atomic in one
     * batch; larger imports use several batches, each queued immediately so all
     * chunks enter Firestore's persistent offline write queue. No background
     * migration ever writes over legacy amounts.
     */
    public void importPortfolio(List<Portfolio.Purchase> imported,
                                List<Portfolio.Asset> importedAssets,
                                Completion completion) {
        importPortfolio(imported, importedAssets, Collections.emptyList(), completion);
    }

    public void importPortfolio(List<Portfolio.Purchase> imported,
                                List<Portfolio.Asset> importedAssets,
                                List<Portfolio.BalanceOperation> importedOperations,
                                Completion completion) {
        if (!authorize(completion)) return;
        new CloudImport(database, assets, purchases, balanceOperations, this::finish)
                .write(imported, importedAssets, importedOperations, completion);
    }

    /** Call before sign-out if the UI needs to ensure every queued change is uploaded. */
    public void flush(Completion completion) {
        if (!authorize(completion)) return;
        finish(database.waitForPendingWrites(), completion);
    }

    private boolean isSignedIn() {
        FirebaseUser user = auth.getCurrentUser();
        return user != null && uid.equals(user.getUid());
    }

    private boolean authorize(Completion completion) {
        if (isSignedIn()) return true;
        done(completion, UserTexts.get(R.string.sign_in_same_google));
        return false;
    }

    private void finish(Task<Void> task, Completion completion) {
        task.addOnCompleteListener(result -> {
            if (!isSignedIn()) {
                done(completion, UserTexts.get(R.string.account_changed_check_saved));
            } else if (result.isSuccessful()) {
                done(completion, null);
            } else {
                done(completion, errorMessage(result.getException()));
            }
        });
    }

    static void done(Completion completion, String error) {
        if (completion != null) completion.done(error);
    }

    static String validationMessage(RuntimeException error) {
        return error instanceof IllegalArgumentException && error.getMessage() != null
                ? error.getMessage() : UserTexts.get(R.string.purchase_not_prepared);
    }

    static String errorMessage(Exception failure) {
        // Tasks.whenAll (batched writes) reports a failed write wrapped in an ExecutionException.
        Throwable error = failure;
        while (error instanceof ExecutionException && error.getCause() != null) error = error.getCause();
        if (error instanceof FirebaseFirestoreException) {
            switch (((FirebaseFirestoreException) error).getCode()) {
                case PERMISSION_DENIED:
                    return UserTexts.get(R.string.cloud_no_access);
                case UNAUTHENTICATED:
                    return UserTexts.get(R.string.google_session_expired);
                case UNAVAILABLE:
                case DEADLINE_EXCEEDED:
                    return UserTexts.get(R.string.cloud_offline);
                case RESOURCE_EXHAUSTED:
                    return UserTexts.get(R.string.firebase_limit);
                default:
                    break;
            }
        }
        return UserTexts.get(R.string.sync_failed);
    }
}
