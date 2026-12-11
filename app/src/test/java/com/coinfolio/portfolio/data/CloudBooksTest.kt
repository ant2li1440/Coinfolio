package com.coinfolio.portfolio.data

import android.os.Looper
import com.coinfolio.portfolio.AppLanguage
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.WriteBatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Portfolio management in the cloud: users/{uid}/portfolios/{id} holds the name and the archive flag;
 * deleting a portfolio for good removes every record in its four collections, then the portfolio itself.
 * The main portfolio (the original paths under users/{uid}) is never touched by these calls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CloudBooksTest {
    private val auth = mock(FirebaseAuth::class.java)
    private val user = mock(FirebaseUser::class.java)
    private val database = mock(FirebaseFirestore::class.java)
    private val home = mock(DocumentReference::class.java)

    /** Every set() as "path" to its fields and options. */
    private val sets = mutableListOf<Triple<String, Map<String, Any?>, SetOptions>>()

    /** Each batch as the list of paths it deletes, in order. */
    private val batches = mutableListOf<MutableList<String>>()

    /** What reading "portfolio/collection" gives; a missing entry is an empty collection. */
    private val contents = mutableMapOf<String, Task<QuerySnapshot>>()
    private val reads = mutableListOf<String>()
    private val results = mutableListOf<String?>()
    private lateinit var repository: CloudRepository

    private fun path(path: String): DocumentReference {
        val document = mock(DocumentReference::class.java)
        `when`(document.path).thenReturn(path)
        return document
    }

    private fun records(vararg paths: String): Task<QuerySnapshot> {
        val snapshot = mock(QuerySnapshot::class.java)
        val documents = paths.map { p ->
            val document = mock(DocumentSnapshot::class.java)
            val reference = path(p)
            `when`(document.reference).thenReturn(reference)
            document
        }
        `when`(snapshot.documents).thenReturn(documents)
        return Tasks.forResult(snapshot)
    }

    @Before fun start() {
        AppLanguage.use(false) // the texts in Russian, the app's own language: a test application starts in en-US
        `when`(user.uid).thenReturn("u1")
        `when`(auth.currentUser).thenReturn(user)
        val users = mock(CollectionReference::class.java)
        `when`(database.collection("users")).thenReturn(users)
        `when`(users.document("u1")).thenReturn(home)
        for (name in listOf("purchases", "assets", "balanceOperations", "otherAssets")) {
            val collection = mock(CollectionReference::class.java)
            `when`(collection.get()).thenAnswer { throw AssertionError("the main portfolio was read: $name") }
            `when`(home.collection(name)).thenReturn(collection)
        }
        val books = mock(CollectionReference::class.java)
        `when`(home.collection("portfolios")).thenReturn(books)
        `when`(books.document(anyString())).thenAnswer { call ->
            val id = call.getArgument<String>(0)
            val book = path("portfolios/$id")
            `when`(book.set(anyMap<String, Any?>(), any(SetOptions::class.java))).thenAnswer {
                sets += Triple("portfolios/$id", it.getArgument<Map<String, Any?>>(0), it.getArgument<SetOptions>(1))
                Tasks.forResult<Void>(null)
            }
            `when`(book.collection(anyString())).thenAnswer { inner ->
                val name = inner.getArgument<String>(0)
                val collection = mock(CollectionReference::class.java)
                `when`(collection.get()).thenAnswer {
                    reads += "$id/$name"
                    contents["$id/$name"] ?: records()
                }
                collection
            }
            book
        }
        `when`(database.batch()).thenAnswer {
            val deletes = mutableListOf<String>()
            batches += deletes
            val batch = mock(WriteBatch::class.java)
            `when`(batch.delete(any(DocumentReference::class.java))).thenAnswer {
                deletes += it.getArgument<DocumentReference>(0).path
                batch
            }
            `when`(batch.commit()).thenReturn(Tasks.forResult<Void>(null))
            batch
        }
        repository = CloudRepository("u1", auth, database)
    }

    private fun run(call: (CloudRepository.Completion) -> Unit): String? {
        results.clear()
        call { results += it }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the caller hears back exactly once", 1, results.size)
        return results.single()
    }

    private val nameRule = "Название портфеля: от 1 до 60 символов."

    @Test fun naming() {
        assertEquals(null, run { repository.upsertBook("b1", "  Долгосрок  ", it) })
        assertEquals(1, sets.size)
        val (where, fields, options) = sets.single()
        assertEquals("portfolios/b1", where)
        assertEquals(setOf("name", "updatedAt"), fields.keys)
        assertEquals("Долгосрок", fields["name"])
        assertTrue(fields["updatedAt"] is FieldValue)
        assertSame("merge keeps the archive flag", SetOptions.merge(), options)
        assertEquals(null, run { repository.upsertBook("b2", "x".repeat(60), it) })
        assertEquals(2, sets.size)
    }

    @Test fun badNamesAndIdsAreRefusedWithoutWriting() {
        assertEquals(nameRule, run { repository.upsertBook("b1", null, it) })
        assertEquals(nameRule, run { repository.upsertBook("b1", "   ", it) })
        assertEquals(nameRule, run { repository.upsertBook("b1", "x".repeat(61), it) })
        assertEquals(nameRule, run { repository.upsertBook("a/b", "Имя", it) })
        assertEquals(nameRule, run { repository.upsertBook("", "Имя", it) })
        assertEquals("Некорректный портфель.", run { repository.archiveBook("a b", true, it) })
        assertEquals("Некорректный портфель.", run { repository.deleteBookForever("a/b", it) })
        assertEquals(0, sets.size)
        assertEquals(0, batches.size)
        assertEquals(listOf<String>(), reads)
    }

    @Test fun archivingOnlyFlipsTheFlag() {
        assertEquals(null, run { repository.archiveBook("b1", true, it) })
        assertEquals(null, run { repository.archiveBook("b1", false, it) })
        assertEquals(listOf(true, false), sets.map { it.second["archived"] })
        assertEquals(listOf(setOf("archived", "updatedAt")), sets.map { it.second.keys }.distinct())
        assertTrue(sets.all { it.third === SetOptions.merge() && it.first == "portfolios/b1" })
        assertEquals(0, batches.size)
    }

    @Test fun aSignedOutUserChangesNothing() {
        `when`(auth.currentUser).thenReturn(null)
        val refusal = "Войдите в тот же аккаунт Google перед изменением портфеля."
        assertEquals(refusal, run { repository.upsertBook("b1", "Имя", it) })
        assertEquals(refusal, run { repository.archiveBook("b1", true, it) })
        assertEquals(refusal, run { repository.deleteBookForever("b1", it) })
        assertEquals(0, sets.size)
        assertEquals(0, batches.size)
        assertEquals(listOf<String>(), reads)
    }

    @Test fun deletingForeverRemovesEveryRecordThenThePortfolio() {
        contents["b1/purchases"] = records("p/1", "p/2")
        contents["b1/balanceOperations"] = records("o/1")
        contents["b1/otherAssets"] = records("x/1")
        assertEquals(null, run { repository.deleteBookForever("b1", it) })
        assertEquals(listOf("b1/purchases", "b1/balanceOperations", "b1/assets", "b1/otherAssets"), reads)
        assertEquals(listOf(listOf("p/1", "p/2", "o/1", "x/1", "portfolios/b1")), batches)
    }

    @Test fun deletesGoInBatchesOf450() {
        contents["b1/purchases"] = records(*(1..900).map { "p/$it" }.toTypedArray())
        assertEquals(null, run { repository.deleteBookForever("b1", it) })
        assertEquals(listOf(450, 450, 1), batches.map { it.size })
        assertEquals("portfolios/b1", batches.last().single())
    }

    @Test fun aFailedDeleteTellsTheRealReason() {
        `when`(database.batch()).thenAnswer {
            val batch = mock(WriteBatch::class.java)
            `when`(batch.delete(any(DocumentReference::class.java))).thenReturn(batch)
            `when`(batch.commit()).thenReturn(Tasks.forException(
                FirebaseFirestoreException("x", FirebaseFirestoreException.Code.PERMISSION_DENIED)))
            batch
        }
        assertEquals("Нет доступа к базе. Проверьте правила Firestore и аккаунт Google.",
            run { repository.deleteBookForever("b1", it) })
    }

    @Test fun aFailedReadStopsBeforeDeleting() {
        contents["b1/purchases"] = records("p/1")
        contents["b1/assets"] = Tasks.forException(
            FirebaseFirestoreException("x", FirebaseFirestoreException.Code.UNAVAILABLE))
        assertEquals("Не удалось прочитать портфель. Проверьте подключение.",
            run { repository.deleteBookForever("b1", it) })
        assertEquals("no batch is even started", listOf<List<String>>(), batches)
    }

    /**
     * Every read is checked before the first delete: a failed read in a later collection leaves a large
     * earlier collection whole (before 3z11 the first full batch of 450 had already been deleted).
     */
    @Test fun aFailedReadDeletesNothingEvenAfterAFullBatch() {
        val committed = mutableListOf<Int>()
        `when`(database.batch()).thenAnswer {
            val deletes = mutableListOf<String>()
            batches += deletes
            val batch = mock(WriteBatch::class.java)
            `when`(batch.delete(any(DocumentReference::class.java))).thenAnswer {
                deletes += it.getArgument<DocumentReference>(0).path
                batch
            }
            `when`(batch.commit()).thenAnswer {
                committed += deletes.size
                Tasks.forResult<Void>(null)
            }
            batch
        }
        contents["b1/purchases"] = records(*(1..451).map { "p/$it" }.toTypedArray())
        contents["b1/balanceOperations"] = Tasks.forException(
            FirebaseFirestoreException("x", FirebaseFirestoreException.Code.UNAVAILABLE))
        assertEquals("Не удалось прочитать портфель. Проверьте подключение.",
            run { repository.deleteBookForever("b1", it) })
        assertEquals(listOf<Int>(), committed)
    }
}
