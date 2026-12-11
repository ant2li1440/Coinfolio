package com.coinfolio.portfolio.data

import android.os.Looper
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.domain.Portfolio
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import java.util.concurrent.ExecutionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Single writes of CloudRepository: each record goes to its own document under users/{uid} (or under an extra
 * portfolio), nothing is written for a broken record or for another account, and the caller hears back
 * exactly once, in plain words, after the server answers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CloudWritesTest {
    private val auth = mock(FirebaseAuth::class.java)
    private val user = mock(FirebaseUser::class.java)
    private val database = mock(FirebaseFirestore::class.java)

    /** Every write as "set path", "delete path" or "flush", in order. */
    private val writes = mutableListOf<String>()

    /** The fields of every set(), by path. */
    private val stored = mutableMapOf<String, Map<String, Any?>>()

    /** What the server answers next; with nothing queued it acknowledges. */
    private val answers = ArrayDeque<Task<Void>>()

    /** Thrown by the next set() instead of queuing it, as Firestore does once it has been shut down. */
    private var refusal: RuntimeException? = null
    private val results = mutableListOf<String?>()
    private lateinit var repository: CloudRepository

    private fun answer(): Task<Void> = answers.removeFirstOrNull() ?: Tasks.forResult(null)

    /** A document whose collections record their writes under [path]. */
    private fun place(path: String): DocumentReference {
        val place = mock(DocumentReference::class.java)
        `when`(place.collection(anyString())).thenAnswer { collection(path + "/" + it.getArgument<String>(0)) }
        return place
    }

    private fun collection(path: String): CollectionReference {
        val collection = mock(CollectionReference::class.java)
        `when`(collection.document(anyString())).thenAnswer {
            val at = path + "/" + it.getArgument<String>(0)
            val document = place(at)
            `when`(document.set(anyMap<String, Any?>())).thenAnswer { call ->
                refusal?.let { error -> throw error }
                writes += "set $at"
                stored[at] = call.getArgument(0)
                answer()
            }
            `when`(document.delete()).thenAnswer {
                writes += "delete $at"
                answer()
            }
            document
        }
        return collection
    }

    @Before fun start() {
        AppLanguage.use(false) // the texts in Russian, the app's own language: a test application starts in en-US
        `when`(user.uid).thenReturn("u1")
        `when`(auth.currentUser).thenReturn(user)
        val users = mock(CollectionReference::class.java)
        `when`(database.collection("users")).thenReturn(users)
        `when`(users.document("u1")).thenAnswer { place("users/u1") }
        `when`(database.waitForPendingWrites()).thenAnswer {
            writes += "flush"
            answer()
        }
        repository = CloudRepository("u1", auth, database)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun run(call: (CloudRepository.Completion) -> Unit): String? {
        results.clear()
        call { results += it }
        idle()
        assertEquals("the caller hears back exactly once", 1, results.size)
        return results.single()
    }

    private val purchase = Portfolio.Purchase("p1", "bitcoin", 0.5, 20000.0, "2024-01-02", 10010.0)
    private val asset = Portfolio.Asset("my-token", "MTK", "My token", "◈")
    private val sale = Portfolio.BalanceOperation.sale("s1", "bitcoin", 0.1, 30000.0, 2990.0, "2024-02-01", "")
    private val other = Portfolio.OtherAsset("o1", "  Вклад ", 1500.0, "RUB")

    /** Every write a screen can make, each on its own record. */
    private fun everyWrite(cloud: CloudRepository) = listOf<(CloudRepository.Completion) -> Unit>(
        { cloud.upsert(purchase, it) }, { cloud.upsertAsset(asset, it) },
        { cloud.upsertBalanceOperation(sale, it) }, { cloud.upsertOtherAsset(other, it) },
        { cloud.delete("p1", it) }, { cloud.deleteBalanceOperation("s1", it) }, { cloud.deleteOtherAsset("o1", it) },
    )

    private fun withoutTimestamp(path: String): Map<String, Any?> {
        val fields = stored.getValue(path)
        assertEquals("the server sets the time", FieldValue.serverTimestamp().javaClass, fields["updatedAt"]?.javaClass)
        return fields - "updatedAt"
    }

    @Test fun eachRecordGoesToItsOwnDocumentAndTheServerAcknowledges() {
        for (write in everyWrite(repository)) assertNull(run(write))
        assertEquals(listOf("set users/u1/purchases/p1", "set users/u1/assets/my-token",
            "set users/u1/balanceOperations/s1", "set users/u1/otherAssets/o1", "delete users/u1/purchases/p1",
            "delete users/u1/balanceOperations/s1", "delete users/u1/otherAssets/o1"), writes)
        assertEquals(mapOf("coin" to "bitcoin", "quantity" to 0.5, "price" to 20000.0, "date" to "2024-01-02",
            "invested" to 10010.0), withoutTimestamp("users/u1/purchases/p1"))
        assertEquals(mapOf("name" to "My token", "symbol" to "MTK"), withoutTimestamp("users/u1/assets/my-token"))
        assertEquals(mapOf("coin" to "bitcoin", "type" to "sale", "quantity" to -0.1, "date" to "2024-02-01",
            "note" to "", "price" to 30000.0, "proceeds" to 2990.0), withoutTimestamp("users/u1/balanceOperations/s1"))
        assertEquals("the name is stored without the spaces around it",
            mapOf("name" to "Вклад", "value" to 1500.0, "currency" to "RUB"),
            withoutTimestamp("users/u1/otherAssets/o1"),
        )
    }

    @Test fun anExtraPortfolioKeepsItsRecordsUnderItsOwnDocument() {
        for (write in everyWrite(CloudRepository("u1", "b1", auth, database))) assertNull(run(write))
        val book = "users/u1/portfolios/b1"
        assertEquals(listOf("set $book/purchases/p1", "set $book/assets/my-token", "set $book/balanceOperations/s1",
            "set $book/otherAssets/o1", "delete $book/purchases/p1", "delete $book/balanceOperations/s1",
            "delete $book/otherAssets/o1"), writes)
    }

    @Test fun aBrokenRecordIsRefusedWithItsReasonAndNothingIsWritten() {
        val fee = Portfolio.BalanceOperation("f1", "bitcoin", Portfolio.FEE, -0.1, "2024-01-02", "")
        val refused = mapOf<String, (CloudRepository.Completion) -> Unit>(
            "Некорректный идентификатор покупки." to {
                repository.upsert(Portfolio.Purchase("a/b", "bitcoin", 1.0, 1.0, "2024-01-01", 1.0), it)
            },
            "Количество должно быть больше нуля и не превышать 10¹⁵." to {
                repository.upsert(Portfolio.Purchase("p2", "bitcoin", 0.0, 1.0, "2024-01-01", 0.0), it)
            },
            "Тикер актива должен содержать от 1 до 24 символов." to {
                repository.upsertAsset(Portfolio.Asset("token", " ", "Token", "◈"), it)
            },
            "Некорректный идентификатор операции с балансом." to {
                repository.upsertBalanceOperation(Portfolio.BalanceOperation("f 1", fee.coin, fee.type, fee.quantity,
                    fee.date, fee.note), it)
            },
            "Количество списанной комиссии должно быть отрицательным." to {
                repository.upsertBalanceOperation(Portfolio.BalanceOperation("f2", fee.coin, fee.type, 0.1,
                    fee.date, fee.note), it)
            },
            "Валюта: USD, EUR или RUB." to {
                repository.upsertOtherAsset(Portfolio.OtherAsset("o2", "Gold", 1.0, "GBP"), it)
            },
        )
        for ((reason, call) in refused) assertEquals(reason, run(call))
        assertEquals("Некорректный идентификатор покупки.", run { repository.delete("a/b", it) })
        assertEquals("Некорректный идентификатор операции с балансом.",
            run { repository.deleteBalanceOperation("", it) })
        assertEquals("Некорректный идентификатор актива.", run { repository.deleteOtherAsset(null, it) })
        assertTrue(writes.isEmpty())
    }

    @Test fun aWriteFirestoreWillNotQueueIsReportedInsteadOfThrown() {
        for (error in listOf(IllegalStateException("The client has already been terminated."),
            IllegalArgumentException(null as String?))) {
            refusal = error
            for (write in everyWrite(repository).take(4)) {
                assertEquals("Не удалось подготовить покупку. Проверьте введённые данные.", run(write))
            }
        }
        assertTrue(writes.isEmpty())
    }

    @Test fun anotherAccountChangesNothing() {
        val flush: (CloudRepository.Completion) -> Unit = { repository.flush(it) }
        val calls = everyWrite(repository) + flush
        for (signedIn in listOf(null, mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn("u2") })) {
            `when`(auth.currentUser).thenReturn(signedIn)
            for (call in calls) assertEquals("Войдите в тот же аккаунт Google перед изменением портфеля.", run(call))
        }
        assertTrue(writes.isEmpty())
    }

    @Test fun aServerRefusalIsToldInPlainWords() {
        val offline = "Нет связи с облаком. Изменения на телефоне ожидают синхронизации."
        val expired = "Сеанс Google истёк. Войдите в аккаунт снова."
        val unknown = "Не удалось синхронизировать портфель. Проверьте подключение и повторите попытку."
        fun refused(code: Code) = FirebaseFirestoreException("x", code)
        val failures = listOf<Pair<Exception, String>>(
            refused(Code.PERMISSION_DENIED) to "Нет доступа к базе. Проверьте правила Firestore и аккаунт Google.",
            refused(Code.UNAUTHENTICATED) to expired,
            refused(Code.UNAVAILABLE) to offline,
            refused(Code.DEADLINE_EXCEEDED) to offline,
            refused(Code.RESOURCE_EXHAUSTED) to "Достигнут лимит Firebase. Проверьте использование в консоли проекта.",
            refused(Code.INTERNAL) to unknown,
            RuntimeException("x") to unknown,
            // Batched writes come back wrapped; the real reason is inside.
            ExecutionException(ExecutionException(refused(Code.UNAUTHENTICATED))) to expired,
        )
        for ((failure, message) in failures) {
            answers += Tasks.forException(failure)
            assertEquals(message, run { repository.upsert(purchase, it) })
        }
        answers += Tasks.forException(refused(Code.UNAVAILABLE))
        assertEquals(offline, run { repository.deleteOtherAsset("o1", it) })
        answers += Tasks.forException(refused(Code.UNAVAILABLE))
        assertEquals(offline, run { repository.flush(it) })
    }

    @Test fun signingOutBeforeTheServerAnswersAsksToCheckAfterSigningInAgain() {
        for (outcome in listOf<(TaskCompletionSource<Void>) -> Unit>({ it.setResult(null) },
            { it.setException(FirebaseFirestoreException("x", Code.PERMISSION_DENIED)) })) {
            `when`(auth.currentUser).thenReturn(user)
            val server = TaskCompletionSource<Void>()
            answers += server.task
            results.clear()
            repository.upsert(purchase) { results += it }
            idle()
            assertTrue("nothing is said before the server answers", results.isEmpty())
            `when`(auth.currentUser).thenReturn(null)
            outcome(server)
            idle()
            assertEquals(listOf("Аккаунт изменился. Проверьте сохранение после повторного входа."), results)
        }
    }

    @Test fun flushWaitsForEveryQueuedWrite() {
        assertNull(run { repository.flush(it) })
        assertEquals(listOf("flush"), writes)
    }

    @Test fun aCallerMayNotWantAnAnswer() {
        repository.upsert(purchase, null)
        repository.delete("a/b", null)
        answers += Tasks.forException(FirebaseFirestoreException("x", Code.UNAVAILABLE))
        repository.delete("p1", null)
        `when`(auth.currentUser).thenReturn(null)
        repository.flush(null)
        idle()
        assertEquals(listOf("set users/u1/purchases/p1", "delete users/u1/purchases/p1"), writes)
    }

    @Test fun aBadAccountOrPortfolioIsRefusedAtOnce() {
        for (uid in listOf(null, "", "u1/other")) {
            val error = assertThrows(IllegalArgumentException::class.java) { CloudRepository(uid, auth, database) }
            assertEquals("Некорректный аккаунт.", error.message)
        }
        for (book in listOf("", "a/b", "x".repeat(129))) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                CloudRepository("u1", book, auth, database)
            }
            assertEquals("Некорректный портфель.", error.message)
        }
    }
}
