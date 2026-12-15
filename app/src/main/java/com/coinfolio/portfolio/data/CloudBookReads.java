package com.coinfolio.portfolio.data;

import com.coinfolio.portfolio.R;
import com.coinfolio.portfolio.domain.BooksTotal;
import com.coinfolio.portfolio.domain.UserTexts;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.QuerySnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Reads whole portfolios once, for the total of all of them: the purchases and balance operations of the main
 * portfolio and of every extra one that is not archived. Nothing is followed or written. A record that does not read
 * is left out, as the listeners leave it out of the open portfolio.
 */
final class CloudBookReads {
    private final DocumentReference user;
    private final CollectionReference books;
    private final BooleanSupplier signedIn;

    CloudBookReads(DocumentReference user, CollectionReference books, BooleanSupplier signedIn) {
        this.user = user;
        this.books = books;
        this.signedIn = signedIn;
    }

    void read(List<CloudRepository.Book> extra, CloudRepository.BooksRead done) {
        if (!signedIn.getAsBoolean()) {
            done.read(null, UserTexts.get(R.string.books_total_signed_out));
            return;
        }
        List<BookRef> read = new ArrayList<>();
        read.add(new BookRef(null, UserTexts.get(R.string.main_portfolio), user));
        for (CloudRepository.Book book : extra) {
            if (!book.archived) read.add(new BookRef(book.id, book.name, books.document(book.id)));
        }
        List<Task<QuerySnapshot>> reads = new ArrayList<>();
        for (BookRef book : read) {
            reads.add(book.base.collection("purchases").get());
            reads.add(book.base.collection("balanceOperations").get());
        }
        Tasks.whenAllComplete(reads).addOnCompleteListener(all -> {
            for (Task<QuerySnapshot> task : reads) {
                if (!task.isSuccessful() || task.getResult() == null) {
                    done.read(null, UserTexts.get(R.string.books_total_read_failed));
                    return;
                }
            }
            List<BooksTotal.Book> result = new ArrayList<>();
            for (int i = 0; i < read.size(); i++) {
                BookRef book = read.get(i);
                result.add(new BooksTotal.Book(book.id, book.name,
                        records(reads.get(2 * i).getResult(), CloudDocuments::parse),
                        records(reads.get(2 * i + 1).getResult(), CloudDocuments::parseBalanceOperation)));
            }
            done.read(Collections.unmodifiableList(result), null);
        });
    }

    private static <T> List<T> records(QuerySnapshot snapshot, Function<DocumentSnapshot, T> parser) {
        List<T> result = new ArrayList<>();
        for (DocumentSnapshot document : snapshot.getDocuments()) {
            try {
                result.add(parser.apply(document));
            } catch (RuntimeException skipped) { /* left out, as the listeners leave it out */ }
        }
        return Collections.unmodifiableList(result);
    }

    /** A portfolio to read: [id] null for the main one, [base] the document its collections hang off. */
    private static final class BookRef {
        final String id, name;
        final DocumentReference base;

        BookRef(String id, String name, DocumentReference base) {
            this.id = id;
            this.name = name;
            this.base = base;
        }
    }
}
