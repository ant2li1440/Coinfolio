package com.coinfolio.portfolio.data;

import static com.coinfolio.portfolio.data.CloudRepository.errorMessage;

import com.coinfolio.portfolio.data.CloudRepository.Observer;
import com.coinfolio.portfolio.domain.Portfolio;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.QuerySnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Follows the five collections of one portfolio for CloudRepository.start and hands them to the screen:
 * purchases, assets and balance operations (ordered, broken ones counted and reported), the extra portfolios
 * and the other assets. Listeners of an earlier start stay silent, and signing out clears the lists already
 * shown. Nothing here writes to the cloud.
 */
final class CloudListeners {
    private final FirebaseAuth auth;
    private final BooleanSupplier signedIn;
    private final CollectionReference purchases;
    private final CollectionReference assets;
    private final CollectionReference balanceOperations;
    private final CollectionReference otherAssets;
    private final CollectionReference books;
    private final List<ListenerRegistration> registrations = new ArrayList<>();
    private FirebaseAuth.AuthStateListener authListener;

    /** Raised by every stop(): a listener of an earlier start sees a newer number and stays silent. */
    private int generation;

    /** [signedIn] tells whether the account of these collections is still the signed-in one. */
    CloudListeners(FirebaseAuth auth, BooleanSupplier signedIn, CollectionReference purchases,
                   CollectionReference assets, CollectionReference balanceOperations,
                   CollectionReference otherAssets, CollectionReference books) {
        this.auth = auth;
        this.signedIn = signedIn;
        this.purchases = purchases;
        this.assets = assets;
        this.balanceOperations = balanceOperations;
        this.otherAssets = otherAssets;
        this.books = books;
    }

    private static final class ParsedSnapshot<T> {
        public List<T> rows;
        public int malformed;
    }

    void start(Observer observer) {
        if (observer == null) throw new IllegalArgumentException("Observer is required");
        stop();
        if (!signedIn.getAsBoolean()) {
            observer.onError("Войдите в аккаунт Google для доступа к портфелю.");
            return;
        }
        final int activeGeneration = generation;
        authListener = firebaseAuth -> {
            if (generation == activeGeneration && !signedIn.getAsBoolean()) signedOut(observer);
        };
        auth.addAuthStateListener(authListener);
        registrations.add(followRecords(purchases, activeGeneration, observer, CloudDocuments::parse,
                PURCHASE_ORDER, observer::onData, observer::onError,
                "Некорректных записей в базе: ", ". Они не включены в расчёт; исходные записи не изменены."));
        registrations.add(books.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (!current(activeGeneration, snapshot, error)) return;
            observer.onBooks(CloudBooks.list(snapshot), snapshot.getMetadata().isFromCache());
        }));
        registrations.add(otherAssets.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (!current(activeGeneration, snapshot, error)) return;
            observer.onOtherAssets(otherAssets(snapshot), snapshot.getMetadata().isFromCache(),
                    snapshot.getMetadata().hasPendingWrites());
        }));
        registrations.add(followRecords(assets, activeGeneration, observer, CloudDocuments::parseAsset,
                ASSET_ORDER, observer::onAssets, observer::onAssetsError,
                "Некорректных дополнительных активов в базе: ",
                ". Их описания не загружены; исходные записи не изменены."));
        registrations.add(followRecords(balanceOperations, activeGeneration, observer,
                CloudDocuments::parseBalanceOperation, OPERATION_ORDER,
                observer::onBalanceOperations, observer::onBalanceOperationsError,
                "Некорректных операций с балансом в базе: ",
                ". Они не включены в расчёт; исходные записи не изменены."));
    }

    /**
     * Whether a portfolio or other-asset snapshot is worth showing: it belongs to the running start, it came
     * without an error, and the account is still signed in. These lists wait quietly otherwise.
     */
    private boolean current(int activeGeneration, QuerySnapshot snapshot, FirebaseFirestoreException error) {
        return generation == activeGeneration && error == null && snapshot != null && signedIn.getAsBoolean();
    }

    /** The other assets in [snapshot] by name; documents that do not read as one are left out. */
    private static List<Portfolio.OtherAsset> otherAssets(QuerySnapshot snapshot) {
        List<Portfolio.OtherAsset> result = new ArrayList<>();
        for (DocumentSnapshot document : snapshot.getDocuments()) {
            try {
                result.add(CloudDocuments.parseOtherAsset(document));
            } catch (IllegalArgumentException skipped) { /* left out */ }
        }
        result.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return Collections.unmodifiableList(result);
    }

    /** Newest first; the id keeps records of one day in a stable order. */
    private static final Comparator<Portfolio.Purchase> PURCHASE_ORDER = (a, b) -> {
        int dateOrder = b.date.compareTo(a.date);
        return dateOrder != 0 ? dateOrder : a.id.compareTo(b.id);
    };
    private static final Comparator<Portfolio.Asset> ASSET_ORDER = (a, b) -> {
        int symbolOrder = a.symbol.compareToIgnoreCase(b.symbol);
        return symbolOrder != 0 ? symbolOrder : a.id.compareTo(b.id);
    };
    private static final Comparator<Portfolio.BalanceOperation> OPERATION_ORDER = (a, b) -> {
        int dateOrder = b.date.compareTo(a.date);
        return dateOrder != 0 ? dateOrder : a.id.compareTo(b.id);
    };

    /** Clears already rendered account data as soon as sign-out occurs. */
    private void signedOut(Observer observer) {
        stop();
        observer.onData(Collections.emptyList(), true, false);
        observer.onAssets(Collections.emptyList(), true, false);
        observer.onBalanceOperations(Collections.emptyList(), true, false);
        observer.onError("Аккаунт изменился. Войдите снова.");
    }

    /** Hands one kind of record to the observer. */
    private interface Delivery<T> {
        void deliver(List<T> rows, boolean fromCache, boolean pendingWrites);
    }

    /**
     * Follows one collection of ledger records. Rows are parsed again only when a document
     * changed; broken ones are left out and counted, and the stored records are never touched.
     */
    private <T> ListenerRegistration followRecords(
            CollectionReference collection, int activeGeneration, Observer observer,
            Function<DocumentSnapshot, T> parser, Comparator<T> order, Delivery<T> delivery,
            Consumer<String> errors, String malformedLead, String malformedTail) {
        ParsedSnapshot<T> parsed = new ParsedSnapshot<>();
        return collection.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (generation != activeGeneration) return;
            if (!signedIn.getAsBoolean()) {
                signedOut(observer);
                return;
            }
            if (error != null) {
                errors.accept(errorMessage(error));
                return;
            }
            if (snapshot == null) return;
            if (parsed.rows == null || !snapshot.getDocumentChanges(MetadataChanges.EXCLUDE).isEmpty()) {
                List<T> result = new ArrayList<>();
                int malformed = 0;
                for (DocumentSnapshot document : snapshot.getDocuments()) {
                    try {
                        result.add(parser.apply(document));
                    } catch (RuntimeException invalid) {
                        malformed++;
                    }
                }
                result.sort(order);
                parsed.rows = Collections.unmodifiableList(result);
                parsed.malformed = malformed;
            }
            int malformed = parsed.malformed;
            delivery.deliver(parsed.rows,
                    snapshot.getMetadata().isFromCache(),
                    snapshot.getMetadata().hasPendingWrites());
            if (malformed > 0) errors.accept(malformedLead + malformed + malformedTail);
        });
    }

    /** Removes every listener of the running start; their late snapshots are ignored. */
    void stop() {
        generation++;
        for (ListenerRegistration registration : registrations) {
            if (registration != null) registration.remove();
        }
        registrations.clear();
        if (authListener != null) {
            auth.removeAuthStateListener(authListener);
            authListener = null;
        }
    }
}
