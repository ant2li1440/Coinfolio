package com.coinfolio.portfolio.data;

import static com.coinfolio.portfolio.data.CloudDocuments.*;
import static com.coinfolio.portfolio.data.CloudRepository.done;
import static com.coinfolio.portfolio.data.CloudRepository.validationMessage;

import com.coinfolio.portfolio.domain.Portfolio;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Writes an imported backup into one portfolio's collections (see CloudRepository.importPortfolio). */
final class CloudImport {
    /** Reports a queued write to the caller once the server answered. */
    interface Finish {
        void then(Task<Void> task, CloudRepository.Completion completion);
    }

    private final FirebaseFirestore database;
    private final CollectionReference assets;
    private final CollectionReference purchases;
    private final CollectionReference balanceOperations;
    private final Finish finish;

    CloudImport(FirebaseFirestore database, CollectionReference assets, CollectionReference purchases,
                CollectionReference balanceOperations, Finish finish) {
        this.database = database;
        this.assets = assets;
        this.purchases = purchases;
        this.balanceOperations = balanceOperations;
        this.finish = finish;
    }

    void write(List<Portfolio.Purchase> imported,
               List<Portfolio.Asset> importedAssets,
               List<Portfolio.BalanceOperation> importedOperations,
               CloudRepository.Completion completion) {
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
            Chunks chunks = new Chunks(database, queued);
            for (Portfolio.Asset asset : checkedAssets) {
                chunks.set(assets.document(asset.id), assetFields(asset));
            }
            for (Portfolio.Purchase purchase : checkedPurchases) {
                chunks.set(purchases.document(purchase.id), fields(purchase));
            }
            for (Portfolio.BalanceOperation operation : checkedOperations) {
                chunks.set(balanceOperations.document(operation.id), balanceOperationFields(operation));
            }
            chunks.close();
            final boolean multipleBatches = queued.size() > 1;
            // Do not await a preceding chunk: while offline, every validated
            // chunk must already be queued instead of existing only in memory.
            finish.then(Tasks.whenAll(queued), error -> done(completion,
                    error != null && multipleBatches ? partialImportMessage(error) : error));
        } catch (RuntimeException failure) {
            String message = validationMessage(failure);
            done(completion, queued.isEmpty() ? message : partialImportMessage(message));
        }
    }

    /** Up to 200 documents per batch; each full batch is committed (queued) at once. */
    private static final class Chunks {
        private final FirebaseFirestore database;
        private final List<Task<Void>> queued;
        private WriteBatch batch;
        private int documentCount;

        Chunks(FirebaseFirestore database, List<Task<Void>> queued) {
            this.database = database;
            this.queued = queued;
            batch = database.batch();
        }

        void set(DocumentReference document, Map<String, Object> fields) {
            batch.set(document, fields);
            if (++documentCount == 200) {
                queued.add(batch.commit());
                batch = database.batch();
                documentCount = 0;
            }
        }

        void close() {
            if (documentCount > 0) queued.add(batch.commit());
        }
    }

    private static String partialImportMessage(String error) {
        return "Часть записей могла сохраниться. Повторите импорт того же файла: "
                + "записи с теми же идентификаторами будут обновлены. " + error;
    }
}
