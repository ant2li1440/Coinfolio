package com.coinfolio.portfolio.data

import android.os.Looper
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.domain.BooksTotal
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.QuerySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The total of all portfolios reads, once, the purchases and balance operations of the main portfolio and of every
 * extra one not archived; a record that does not read is left out; a failed read gives an error and no records.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CloudBookReadsTest {
    private val auth = mock(FirebaseAuth::class.java)
    private val user = mock(FirebaseUser::class.java)
    private val database = mock(FirebaseFirestore::class.java)

    /** What reading "portfolio/collection" gives ("main" for the main portfolio); missing is an empty collection. */
    private val contents = mutableMapOf<String, Task<QuerySnapshot>>()
    private val reads = mutableListOf<String>()
    private lateinit var repository: CloudRepository

    private fun document(id: String, vararg fields: Pair<String, Any?>): DocumentSnapshot {
        val map = mapOf(*fields)
        val document = mock(DocumentSnapshot::class.java)
        `when`(document.id).thenReturn(id)
        `when`(document.get(anyString())).thenAnswer { map[it.getArgument(0)] }
        `when`(document.contains(anyString())).thenAnswer { map.containsKey(it.getArgument<String>(0)) }
        return document
    }

    private fun records(vararg documents: DocumentSnapshot): Task<QuerySnapshot> {
        val snapshot = mock(QuerySnapshot::class.java)
        `when`(snapshot.documents).thenReturn(documents.toList())
        return Tasks.forResult(snapshot)
    }

    private fun base(name: String): DocumentReference {
        val base = mock(DocumentReference::class.java)
        `when`(base.collection(anyString())).thenAnswer { call ->
            val collection = call.getArgument<String>(0)
            val reference = mock(CollectionReference::class.java)
            `when`(reference.get()).thenAnswer {
                reads += "$name/$collection"
                contents["$name/$collection"] ?: records()
            }
            reference
        }
        return base
    }

    @Before fun start() {
        AppLanguage.use(false)
        `when`(user.uid).thenReturn("u1")
        `when`(auth.currentUser).thenReturn(user)
        val users = mock(CollectionReference::class.java)
        val home = base("main")
        val books = mock(CollectionReference::class.java)
        `when`(database.collection("users")).thenReturn(users)
        `when`(users.document("u1")).thenReturn(home)
        `when`(home.collection("portfolios")).thenReturn(books)
        `when`(books.document(anyString())).thenAnswer { base(it.getArgument(0)) }
        repository = CloudRepository("u1", auth, database)
    }

    private fun read(books: List<CloudRepository.Book>): Pair<List<BooksTotal.Book>?, String?> {
        val heard = mutableListOf<Pair<List<BooksTotal.Book>?, String?>>()
        repository.readAllBooks(books) { read, error -> heard += read to error }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the caller hears back exactly once", 1, heard.size)
        return heard.single()
    }

    private fun purchase(id: String, coin: String) =
        document(id, "coin" to coin, "quantity" to 1.0, "price" to 10.0, "date" to "2024-01-10", "invested" to 10.0)

    @Test fun theMainPortfolioAndEveryOneNotArchivedAreRead() {
        contents["main/purchases"] = records(purchase("p1", "bitcoin"), document("broken", "coin" to "bitcoin"))
        contents["main/balanceOperations"] = records(document("s1", "coin" to "bitcoin", "type" to "sale",
            "quantity" to -0.5, "date" to "2024-02-01", "note" to "", "price" to 20.0, "proceeds" to 10.0))
        contents["b1/purchases"] = records(purchase("p2", "ethereum"))

        val (books, error) = read(listOf(
            CloudRepository.Book("b1", "Трейдинг"),
            CloudRepository.Book("b2", "Старый", true),
        ))

        assertNull(error)
        val read = requireNotNull(books)
        assertEquals(listOf(null, "b1"), read.map { it.id })
        assertEquals(listOf("Основной", "Трейдинг"), read.map { it.name })
        // The record that does not read is left out.
        assertEquals(listOf(listOf("p1"), listOf("p2")), read.map { book -> book.purchases.map { it.id } })
        assertEquals(listOf(listOf("s1"), emptyList()), read.map { book -> book.operations.map { it.id } })
        assertEquals(-0.5, read[0].operations.single().quantity, 0.0)
        // The archived portfolio is not read.
        assertEquals(
            listOf("main/purchases", "main/balanceOperations", "b1/purchases", "b1/balanceOperations"),
            reads,
        )
    }

    @Test fun aFailedReadGivesTheErrorAndNoRecords() {
        contents["b1/balanceOperations"] =
            Tasks.forException(FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED))

        val (books, error) = read(listOf(CloudRepository.Book("b1", "Трейдинг")))

        assertNull(books)
        assertEquals("Не удалось прочитать портфели. Проверьте подключение.", error)
    }

    @Test fun nothingIsReadWithoutTheAccountSignedIn() {
        `when`(auth.currentUser).thenReturn(null)

        val (books, error) = read(listOf(CloudRepository.Book("b1", "Трейдинг")))

        assertNull(books)
        assertEquals("Войдите в аккаунт Google, чтобы посчитать итог всех портфелей.", error)
        assertEquals(emptyList<String>(), reads)
    }
}
