package com.coinfolio.portfolio.data;

import static com.coinfolio.portfolio.data.CloudDocuments.validId;
import static com.coinfolio.portfolio.data.CloudRepository.done;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.data.CloudRepository.Book;
import com.coinfolio.portfolio.data.CloudRepository.Completion;
import com.coinfolio.portfolio.domain.UserTexts;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Portfolios besides the main one: users/{uid}/portfolios/{id} holds the name and the archive flag,
 * and each portfolio keeps its records in its own collections. The caller checks the account first.
 */
final class CloudBooks {
    private final FirebaseFirestore database;
    private final CollectionReference books;
    private final CloudImport.Finish finish;

    CloudBooks(FirebaseFirestore database, CollectionReference books, CloudImport.Finish finish) {
        this.database = database;
        this.books = books;
        this.finish = finish;
    }

    /** The named portfolios in [snapshot], by name; documents without a name or a valid id are left out. */
    static List<Book> list(QuerySnapshot snapshot) {
        List<Book> result = new ArrayList<>();
        for (DocumentSnapshot document : snapshot.getDocuments()) {
            Object name = document.get("name");
            if (name instanceof String && validId(document.getId())) {
                boolean archived = Boolean.TRUE.equals(document.get("archived"));
                result.add(new Book(document.getId(), (String) name, archived));
            }
        }
        result.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return Collections.unmodifiableList(result);
    }

    void upsertBook(String id, String name, Completion completion) {
        String clean = name == null ? "" : name.trim();
        if (!validId(id) || clean.isEmpty() || clean.length() > 60) {
            done(completion, UserTexts.get(R.string.portfolio_name_length));
            return;
        }
        Map<String, Object> fields = new HashMap<>();
        fields.put("name", clean);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        finish.then(books.document(id).set(fields, com.google.firebase.firestore.SetOptions.merge()), completion);
    }

    /** Moves a portfolio to the archive or back; nothing inside it is touched. */
    void archiveBook(String id, boolean archived, Completion completion) {
        if (!validId(id)) { done(completion, UserTexts.get(R.string.invalid_portfolio)); return; }
        Map<String, Object> fields = new HashMap<>();
        fields.put("archived", archived);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        finish.then(books.document(id).set(fields, com.google.firebase.firestore.SetOptions.merge()), completion);
    }

    /** Deletes an archived portfolio for good: every record in it, then the portfolio itself. */
    void deleteBookForever(String id, Completion completion) {
        if (!validId(id)) { done(completion, UserTexts.get(R.string.invalid_portfolio)); return; }
        com.google.firebase.firestore.DocumentReference base = books.document(id);
        String[] names = {"purchases", "balanceOperations", "assets", "otherAssets"};
        List<Task<com.google.firebase.firestore.QuerySnapshot>> reads = new ArrayList<>();
        for (String n : names) reads.add(base.collection(n).get());
        Tasks.whenAllComplete(reads).addOnCompleteListener(all -> {
            // Every read is checked before the first delete, so a failed read leaves the portfolio whole.
            for (Task<com.google.firebase.firestore.QuerySnapshot> read : reads) {
                if (!read.isSuccessful() || read.getResult() == null) {
                    done(completion, UserTexts.get(R.string.portfolio_not_read));
                    return;
                }
            }
            List<Task<Void>> queued = new ArrayList<>();
            WriteBatch batch = database.batch(); int size = 0;
            for (Task<com.google.firebase.firestore.QuerySnapshot> read : reads) {
                for (DocumentSnapshot doc : read.getResult().getDocuments()) {
                    batch.delete(doc.getReference());
                    if (++size == 450) { queued.add(batch.commit()); batch = database.batch(); size = 0; }
                }
            }
            batch.delete(base);
            queued.add(batch.commit());
            finish.then(Tasks.whenAll(queued), completion);
        });
    }
}
