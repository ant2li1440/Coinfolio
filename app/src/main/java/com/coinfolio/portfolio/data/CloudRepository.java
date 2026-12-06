package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.*;

import com.coinfolio.portfolio.domain.*;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    private ListenerRegistration registration;
    private ListenerRegistration assetsRegistration;
    private ListenerRegistration balanceOperationsRegistration;
    private ListenerRegistration otherAssetsRegistration;
    private final CollectionReference otherAssets;
    private FirebaseAuth.AuthStateListener authListener;
    private int generation;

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
            throw new IllegalArgumentException("Некорректный аккаунт.");
        }
        this.uid = uid;
        this.auth = auth;
        this.database = database;
        if (book != null && !validId(book)) throw new IllegalArgumentException("Некорректный портфель.");
        com.google.firebase.firestore.DocumentReference user = database.collection("users").document(uid);
        books = user.collection("portfolios");
        com.google.firebase.firestore.DocumentReference base = book == null ? user : books.document(book);
        purchases = base.collection("purchases");
        assets = base.collection("assets");
        balanceOperations = base.collection("balanceOperations");
        otherAssets = base.collection("otherAssets");
    }

    private final CollectionReference books;
    private ListenerRegistration booksRegistration;

    public void upsertBook(String id, String name, Completion completion) {
        if (!authorize(completion)) return;
        String clean = name == null ? "" : name.trim();
        if (!validId(id) || clean.isEmpty() || clean.length() > 60) {
            done(completion, "Название портфеля: от 1 до 60 символов.");
            return;
        }
        Map<String, Object> fields = new HashMap<>();
        fields.put("name", clean);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        finish(books.document(id).set(fields, com.google.firebase.firestore.SetOptions.merge()), completion);
    }

    /** Moves a portfolio to the archive or back; nothing inside it is touched. */
    public void archiveBook(String id, boolean archived, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) { done(completion, "Некорректный портфель."); return; }
        Map<String, Object> fields = new HashMap<>();
        fields.put("archived", archived);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        finish(books.document(id).set(fields, com.google.firebase.firestore.SetOptions.merge()), completion);
    }

    /** Deletes an archived portfolio for good: every record in it, then the portfolio itself. */
    public void deleteBookForever(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) { done(completion, "Некорректный портфель."); return; }
        com.google.firebase.firestore.DocumentReference base = books.document(id);
        String[] names = {"purchases", "balanceOperations", "assets", "otherAssets"};
        List<Task<com.google.firebase.firestore.QuerySnapshot>> reads = new ArrayList<>();
        for (String n : names) reads.add(base.collection(n).get());
        Tasks.whenAllComplete(reads).addOnCompleteListener(all -> {
            List<Task<Void>> queued = new ArrayList<>();
            WriteBatch batch = database.batch(); int size = 0;
            for (Task<com.google.firebase.firestore.QuerySnapshot> read : reads) {
                if (!read.isSuccessful() || read.getResult() == null) {
                    done(completion, "Не удалось прочитать портфель. Проверьте подключение.");
                    return;
                }
                for (DocumentSnapshot doc : read.getResult().getDocuments()) {
                    batch.delete(doc.getReference());
                    if (++size == 450) { queued.add(batch.commit()); batch = database.batch(); size = 0; }
                }
            }
            batch.delete(base);
            queued.add(batch.commit());
            finish(Tasks.whenAll(queued), completion);
        });
    }


    private static final class ParsedSnapshot<T> {
        public List<T> rows;
        public int malformed;
    }

    @Override public void start(Observer observer) {
        if (observer == null) throw new IllegalArgumentException("Observer is required");
        stop();
        if (!isSignedIn()) {
            observer.onError("Войдите в аккаунт Google для доступа к портфелю.");
            return;
        }
        final int activeGeneration = generation;
        authListener = firebaseAuth -> {
            if (generation == activeGeneration && !isSignedIn()) {
                stop();
                // Clear already rendered account data as soon as sign-out occurs.
                observer.onData(Collections.emptyList(), true, false);
                observer.onAssets(Collections.emptyList(), true, false);
                observer.onBalanceOperations(Collections.emptyList(), true, false);
                observer.onError("Аккаунт изменился. Войдите снова.");
            }
        };
        auth.addAuthStateListener(authListener);
        ParsedSnapshot<Portfolio.Purchase> parsedPurchases = new ParsedSnapshot<>();
        registration = purchases.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (generation != activeGeneration) return;
            if (!isSignedIn()) {
                stop();
                observer.onData(Collections.emptyList(), true, false);
                observer.onAssets(Collections.emptyList(), true, false);
                observer.onBalanceOperations(Collections.emptyList(), true, false);
                observer.onError("Аккаунт изменился. Войдите снова.");
                return;
            }
            if (error != null) {
                observer.onError(errorMessage(error));
                return;
            }
            if (snapshot == null) return;
            if (parsedPurchases.rows == null || !snapshot.getDocumentChanges(MetadataChanges.EXCLUDE).isEmpty()) {
                List<Portfolio.Purchase> result = new ArrayList<>();
                int malformed = 0;
                for (DocumentSnapshot document : snapshot.getDocuments()) {
                    try {
                        result.add(parse(document));
                    } catch (RuntimeException invalid) {
                        malformed++;
                    }
                }
                result.sort((a, b) -> {
                    int dateOrder = b.date.compareTo(a.date);
                    return dateOrder != 0 ? dateOrder : a.id.compareTo(b.id);
                });
                parsedPurchases.rows = Collections.unmodifiableList(result);
                parsedPurchases.malformed = malformed;
            }
            int malformed = parsedPurchases.malformed;
            observer.onData(parsedPurchases.rows,
                    snapshot.getMetadata().isFromCache(),
                    snapshot.getMetadata().hasPendingWrites());
            if (malformed > 0) {
                observer.onError("Некорректных записей в базе: " + malformed
                        + ". Они не включены в расчёт; исходные записи не изменены.");
            }
        });
        ParsedSnapshot<Portfolio.Asset> parsedAssets = new ParsedSnapshot<>();
        booksRegistration = books.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (generation != activeGeneration || error != null || snapshot == null || !isSignedIn()) return;
            List<Book> result = new ArrayList<>();
            for (DocumentSnapshot document : snapshot.getDocuments()) {
                Object name = document.get("name");
                if (name instanceof String && validId(document.getId())) {
                    boolean archived = Boolean.TRUE.equals(document.get("archived"));
                    result.add(new Book(document.getId(), (String) name, archived));
                }
            }
            result.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
            observer.onBooks(Collections.unmodifiableList(result), snapshot.getMetadata().isFromCache());
        });
        otherAssetsRegistration = otherAssets.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (generation != activeGeneration || error != null || snapshot == null || !isSignedIn()) return;
            List<Portfolio.OtherAsset> result = new ArrayList<>();
            for (DocumentSnapshot document : snapshot.getDocuments()) {
                Object name = document.get("name"), value = document.get("value"), currency = document.get("currency");
                if (!(name instanceof String) || !(value instanceof Number) || !(currency instanceof String)) continue;
                Portfolio.OtherAsset asset = new Portfolio.OtherAsset(document.getId(), (String) name,
                        ((Number) value).doubleValue(), (String) currency);
                try {
                    Portfolio.validate(asset);
                    result.add(asset);
                } catch (IllegalArgumentException skipped) { /* left out */ }
            }
            result.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
            observer.onOtherAssets(Collections.unmodifiableList(result), snapshot.getMetadata().isFromCache(),
                    snapshot.getMetadata().hasPendingWrites());
        });
        assetsRegistration = assets.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (generation != activeGeneration) return;
            if (!isSignedIn()) {
                stop();
                observer.onData(Collections.emptyList(), true, false);
                observer.onAssets(Collections.emptyList(), true, false);
                observer.onBalanceOperations(Collections.emptyList(), true, false);
                observer.onError("Аккаунт изменился. Войдите снова.");
                return;
            }
            if (error != null) {
                observer.onAssetsError(errorMessage(error));
                return;
            }
            if (snapshot == null) return;
            if (parsedAssets.rows == null || !snapshot.getDocumentChanges(MetadataChanges.EXCLUDE).isEmpty()) {
                List<Portfolio.Asset> result = new ArrayList<>();
                int malformed = 0;
                for (DocumentSnapshot document : snapshot.getDocuments()) {
                    try {
                        result.add(parseAsset(document));
                    } catch (RuntimeException invalid) {
                        malformed++;
                    }
                }
                result.sort((a, b) -> {
                    int symbolOrder = a.symbol.compareToIgnoreCase(b.symbol);
                    return symbolOrder != 0 ? symbolOrder : a.id.compareTo(b.id);
                });
                parsedAssets.rows = Collections.unmodifiableList(result);
                parsedAssets.malformed = malformed;
            }
            int malformed = parsedAssets.malformed;
            observer.onAssets(parsedAssets.rows,
                    snapshot.getMetadata().isFromCache(),
                    snapshot.getMetadata().hasPendingWrites());
            if (malformed > 0) {
                observer.onAssetsError("Некорректных дополнительных активов в базе: " + malformed
                        + ". Их описания не загружены; исходные записи не изменены.");
            }
        });
        ParsedSnapshot<Portfolio.BalanceOperation> parsedOperations = new ParsedSnapshot<>();
        balanceOperationsRegistration = balanceOperations.addSnapshotListener(MetadataChanges.INCLUDE,
                (snapshot, error) -> {
            if (generation != activeGeneration) return;
            if (!isSignedIn()) {
                stop();
                observer.onData(Collections.emptyList(), true, false);
                observer.onAssets(Collections.emptyList(), true, false);
                observer.onBalanceOperations(Collections.emptyList(), true, false);
                observer.onError("Аккаунт изменился. Войдите снова.");
                return;
            }
            if (error != null) {
                observer.onBalanceOperationsError(errorMessage(error));
                return;
            }
            if (snapshot == null) return;
            if (parsedOperations.rows == null || !snapshot.getDocumentChanges(MetadataChanges.EXCLUDE).isEmpty()) {
                List<Portfolio.BalanceOperation> result = new ArrayList<>();
                int malformed = 0;
                for (DocumentSnapshot document : snapshot.getDocuments()) {
                    try {
                        result.add(parseBalanceOperation(document));
                    } catch (RuntimeException invalid) {
                        malformed++;
                    }
                }
                result.sort((a, b) -> {
                    int dateOrder = b.date.compareTo(a.date);
                    return dateOrder != 0 ? dateOrder : a.id.compareTo(b.id);
                });
                parsedOperations.rows = Collections.unmodifiableList(result);
                parsedOperations.malformed = malformed;
            }
            int malformed = parsedOperations.malformed;
            observer.onBalanceOperations(parsedOperations.rows,
                    snapshot.getMetadata().isFromCache(),
                    snapshot.getMetadata().hasPendingWrites());
            if (malformed > 0) {
                observer.onBalanceOperationsError("Некорректных операций с балансом в базе: " + malformed
                        + ". Они не включены в расчёт; исходные записи не изменены.");
            }
        });
    }

    @Override public void stop() {
        generation++;
        if (registration != null) {
            registration.remove();
            registration = null;
        }
        if (assetsRegistration != null) {
            assetsRegistration.remove();
            assetsRegistration = null;
        }
        if (otherAssetsRegistration != null) {
            otherAssetsRegistration.remove();
            otherAssetsRegistration = null;
        }
        if (balanceOperationsRegistration != null) {
            balanceOperationsRegistration.remove();
            balanceOperationsRegistration = null;
        }
        if (booksRegistration != null) {
            booksRegistration.remove();
            booksRegistration = null;
        }
        if (authListener != null) {
            auth.removeAuthStateListener(authListener);
            authListener = null;
        }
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
            Map<String, Object> fields = new HashMap<>();
            fields.put("name", asset.name.trim());
            fields.put("value", asset.value);
            fields.put("currency", asset.currency);
            fields.put("updatedAt", FieldValue.serverTimestamp());
            finish(otherAssets.document(asset.id).set(fields), completion);
        } catch (RuntimeException invalid) {
            done(completion, validationMessage(invalid));
        }
    }

    public void deleteOtherAsset(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) { done(completion, "Некорректный идентификатор актива."); return; }
        finish(otherAssets.document(id).delete(), completion);
    }

    public void deleteBalanceOperation(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) {
            done(completion, "Некорректный идентификатор операции с балансом.");
            return;
        }
        finish(balanceOperations.document(id).delete(), completion);
    }

    public void delete(String id, Completion completion) {
        if (!authorize(completion)) return;
        if (!validId(id)) {
            done(completion, "Некорректный идентификатор покупки.");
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
        if (imported == null || importedAssets == null || importedOperations == null) {
            done(completion, "В файле отсутствует список покупок, активов или операций с балансом.");
            return;
        }
        final List<Portfolio.Purchase> checkedPurchases;
        final List<Portfolio.Asset> checkedAssets;
        final List<Portfolio.BalanceOperation> checkedOperations;
        try {
            // Stable list snapshots ensure that validation and scheduling process
            // the same records even if a caller changes its list afterwards.
            checkedPurchases = new ArrayList<>(imported);
            checkedAssets = new ArrayList<>(importedAssets);
            checkedOperations = new ArrayList<>(importedOperations);
            Set<String> ids = new HashSet<>();
            for (Portfolio.Purchase purchase : checkedPurchases) {
                validate(purchase);
                if (!ids.add(purchase.id)) {
                    throw new IllegalArgumentException("В файле повторяются идентификаторы покупок.");
                }
            }
            Set<String> assetIds = new HashSet<>();
            for (Portfolio.Asset asset : checkedAssets) {
                Portfolio.validateAsset(asset);
                if (!assetIds.add(asset.id)) {
                    throw new IllegalArgumentException("В файле повторяются идентификаторы активов.");
                }
            }
            Set<String> operationIds = new HashSet<>();
            for (Portfolio.BalanceOperation operation : checkedOperations) {
                validate(operation);
                if (!operationIds.add(operation.id)) {
                    throw new IllegalArgumentException("В файле повторяются идентификаторы операций с балансом.");
                }
            }
        } catch (RuntimeException invalid) {
            done(completion, validationMessage(invalid));
            return;
        }
        if (checkedPurchases.isEmpty() && checkedAssets.isEmpty() && checkedOperations.isEmpty()) {
            done(completion, null);
            return;
        }
        List<Task<Void>> queued = new ArrayList<>();
        try {
            WriteBatch batch = database.batch();
            int documentCount = 0;
            for (Portfolio.Asset asset : checkedAssets) {
                batch.set(assets.document(asset.id), assetFields(asset));
                if (++documentCount == 200) {
                    queued.add(batch.commit());
                    batch = database.batch();
                    documentCount = 0;
                }
            }
            for (Portfolio.Purchase purchase : checkedPurchases) {
                batch.set(purchases.document(purchase.id), fields(purchase));
                if (++documentCount == 200) {
                    queued.add(batch.commit());
                    batch = database.batch();
                    documentCount = 0;
                }
            }
            for (Portfolio.BalanceOperation operation : checkedOperations) {
                batch.set(balanceOperations.document(operation.id), balanceOperationFields(operation));
                if (++documentCount == 200) {
                    queued.add(batch.commit());
                    batch = database.batch();
                    documentCount = 0;
                }
            }
            if (documentCount > 0) queued.add(batch.commit());
            final boolean multipleBatches = queued.size() > 1;
            // Do not await a preceding chunk: while offline, every validated
            // chunk must already be queued instead of existing only in memory.
            finish(Tasks.whenAll(queued), error -> done(completion,
                    error != null && multipleBatches ? partialImportMessage(error) : error));
        } catch (RuntimeException failure) {
            String message = validationMessage(failure);
            done(completion, queued.isEmpty() ? message : partialImportMessage(message));
        }
    }

    private static String partialImportMessage(String error) {
        return "Часть записей могла сохраниться. Повторите импорт того же файла: "
                + "записи с теми же идентификаторами будут обновлены. " + error;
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
        done(completion, "Войдите в тот же аккаунт Google перед изменением портфеля.");
        return false;
    }

    private void finish(Task<Void> task, Completion completion) {
        task.addOnCompleteListener(result -> {
            if (!isSignedIn()) {
                done(completion, "Аккаунт изменился. Проверьте сохранение после повторного входа.");
            } else if (result.isSuccessful()) {
                done(completion, null);
            } else {
                done(completion, errorMessage(result.getException()));
            }
        });
    }

    private static void done(Completion completion, String error) {
        if (completion != null) completion.done(error);
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,128}");
    }

    private static void validate(Portfolio.Purchase purchase) {
        if (purchase == null || !validId(purchase.id)) {
            throw new IllegalArgumentException("Некорректный идентификатор покупки.");
        }
        Portfolio.validate(purchase);
    }

    private static void validate(Portfolio.BalanceOperation operation) {
        if (operation == null || !validId(operation.id)) {
            throw new IllegalArgumentException("Некорректный идентификатор операции с балансом.");
        }
        Portfolio.validate(operation);
    }

    private static Map<String, Object> fields(Portfolio.Purchase purchase) {
        Map<String, Object> result = new HashMap<>();
        result.put("coin", purchase.coin);
        result.put("quantity", purchase.quantity);
        result.put("price", purchase.price);
        result.put("date", purchase.date);
        result.put("invested", purchase.invested);
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    private static Portfolio.Purchase parse(DocumentSnapshot document) {
        Object coin = document.get("coin");
        Object quantity = document.get("quantity");
        Object price = document.get("price");
        Object date = document.get("date");
        if (!(coin instanceof String) || !(quantity instanceof Number)
                || !(price instanceof Number) || !(date instanceof String)) {
            throw new IllegalArgumentException("Некорректная запись.");
        }
        // An absent amount is a v1.0 record. A present null/string/invalid
        // number is corrupt data and must not silently become a derived amount.
        double amount = ((Number) quantity).doubleValue() * ((Number) price).doubleValue();
        if (document.contains("invested")) {
            Object invested = document.get("invested");
            if (!(invested instanceof Number)) {
                throw new IllegalArgumentException("Некорректная сумма покупки.");
            }
            amount = ((Number) invested).doubleValue();
        }
        Portfolio.Purchase purchase = new Portfolio.Purchase(document.getId(), (String) coin,
                ((Number) quantity).doubleValue(), ((Number) price).doubleValue(), (String) date,
                amount);
        validate(purchase);
        return purchase;
    }

    private static Map<String, Object> assetFields(Portfolio.Asset asset) {
        Map<String, Object> result = new HashMap<>();
        result.put("name", asset.name);
        result.put("symbol", asset.symbol);
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    private static Portfolio.Asset parseAsset(DocumentSnapshot document) {
        Object name = document.get("name");
        Object symbol = document.get("symbol");
        if (!(name instanceof String) || !(symbol instanceof String)) {
            throw new IllegalArgumentException("Некорректное описание актива.");
        }
        Portfolio.Asset asset = new Portfolio.Asset(document.getId(), (String) symbol,
                (String) name, "◈");
        Portfolio.validateAsset(asset);
        return asset;
    }

    private static Map<String, Object> balanceOperationFields(Portfolio.BalanceOperation operation) {
        Map<String, Object> result = new HashMap<>();
        result.put("coin", operation.coin);
        result.put("type", operation.type);
        result.put("quantity", operation.quantity);
        result.put("date", operation.date);
        result.put("note", operation.note);
        if (operation.isPriced()) {
            result.put("price", operation.price);
            result.put("proceeds", operation.proceeds);
        }
        result.put("updatedAt", FieldValue.serverTimestamp());
        return result;
    }

    private static Portfolio.BalanceOperation parseBalanceOperation(DocumentSnapshot document) {
        Object coin = document.get("coin");
        Object type = document.get("type");
        Object quantity = document.get("quantity");
        Object date = document.get("date");
        Object note = document.get("note");
        if (!(coin instanceof String) || !(type instanceof String)
                || !(quantity instanceof Number) || !(date instanceof String)
                || !(note instanceof String)) {
            throw new IllegalArgumentException("Некорректная операция с балансом.");
        }
        double price = Double.NaN, proceeds = Double.NaN;
        if (Portfolio.SALE.equals(type) || Portfolio.INCOME.equals(type)) {
            Object rawPrice = document.get("price"), rawProceeds = document.get("proceeds");
            if (!(rawPrice instanceof Number) || !(rawProceeds instanceof Number))
                throw new IllegalArgumentException("Некорректная продажа.");
            price = ((Number) rawPrice).doubleValue();
            proceeds = ((Number) rawProceeds).doubleValue();
        }
        Portfolio.BalanceOperation operation = new Portfolio.BalanceOperation(document.getId(),
                (String) coin, (String) type, ((Number) quantity).doubleValue(),
                (String) date, (String) note, price, proceeds);
        validate(operation);
        return operation;
    }

    private static String validationMessage(RuntimeException error) {
        return error instanceof IllegalArgumentException && error.getMessage() != null
                ? error.getMessage() : "Не удалось подготовить покупку. Проверьте введённые данные.";
    }

    private static String errorMessage(Exception error) {
        if (error instanceof FirebaseFirestoreException) {
            switch (((FirebaseFirestoreException) error).getCode()) {
                case PERMISSION_DENIED:
                    return "Нет доступа к базе. Проверьте правила Firestore и аккаунт Google.";
                case UNAUTHENTICATED:
                    return "Сеанс Google истёк. Войдите в аккаунт снова.";
                case UNAVAILABLE:
                case DEADLINE_EXCEEDED:
                    return "Нет связи с облаком. Изменения на телефоне ожидают синхронизации.";
                case RESOURCE_EXHAUSTED:
                    return "Достигнут лимит Firebase. Проверьте использование в консоли проекта.";
                default:
                    break;
            }
        }
        return "Не удалось синхронизировать портфель. Проверьте подключение и повторите попытку.";
    }
}
