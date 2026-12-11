package com.coinfolio.portfolio.data

import android.os.Looper
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.domain.Portfolio
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.WriteBatch
import org.junit.Assert.assertEquals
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
 * Importing a backup into the cloud: the whole file is checked before anything is written,
 * writes go out in batches of at most 200 documents (assets, then purchases, then operations),
 * and a failure after the first batch says that part of the file may already be saved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CloudImportTest {
    private val auth = mock(FirebaseAuth::class.java)
    private val user = mock(FirebaseUser::class.java)
    private val database = mock(FirebaseFirestore::class.java)

    /** Each batch as the list of "collection/id" it was given, in order. */
    private val batches = mutableListOf<MutableList<String>>()

    /** The batches sent to the server. */
    private val committed = mutableListOf<List<String>>()
    private val commits = ArrayDeque<Task<Void>>()
    private var failSetAt = -1
    private val results = mutableListOf<String?>()
    private lateinit var repository: CloudRepository

    private fun collection(name: String): CollectionReference {
        val collection = mock(CollectionReference::class.java)
        `when`(collection.document(anyString())).thenAnswer {
            val document = mock(DocumentReference::class.java)
            `when`(document.path).thenReturn(name + "/" + it.getArgument<String>(0))
            document
        }
        return collection
    }

    @Before fun start() {
        AppLanguage.use(false) // the texts in Russian, the app's own language: a test application starts in en-US
        `when`(user.uid).thenReturn("u1")
        `when`(auth.currentUser).thenReturn(user)
        val users = mock(CollectionReference::class.java)
        val home = mock(DocumentReference::class.java)
        `when`(database.collection("users")).thenReturn(users)
        `when`(users.document("u1")).thenReturn(home)
        for (name in listOf("portfolios", "purchases", "assets", "balanceOperations", "otherAssets")) {
            val collection = collection(name)
            `when`(home.collection(name)).thenReturn(collection)
        }
        `when`(database.batch()).thenAnswer {
            val writes = mutableListOf<String>()
            batches += writes
            val batch = mock(WriteBatch::class.java)
            `when`(batch.set(any(DocumentReference::class.java), anyMap<String, Any>())).thenAnswer {
                if (batches.sumOf { b -> b.size } == failSetAt) throw IllegalStateException("broken")
                writes += it.getArgument<DocumentReference>(0).path
                batch
            }
            `when`(batch.commit()).thenAnswer {
                committed += writes.toList()
                commits.removeFirstOrNull() ?: Tasks.forResult<Void>(null)
            }
            batch
        }
        repository = CloudRepository("u1", auth, database)
    }

    private fun purchase(id: String) = Portfolio.Purchase(id, "bitcoin", 1.0, 10.0, "2024-01-01", 10.0)
    private fun asset(id: String) = Portfolio.Asset(id, "T", "Token", "◈")
    private fun fee(id: String) = Portfolio.BalanceOperation(id, "bitcoin", Portfolio.FEE, -0.1, "2024-01-02", "",
        Double.NaN, Double.NaN)

    private fun import(
        purchases: List<Portfolio.Purchase>?, assets: List<Portfolio.Asset>? = emptyList(),
        operations: List<Portfolio.BalanceOperation>? = emptyList(),
    ): String? {
        results.clear()
        repository.importPortfolio(purchases, assets, operations) { results += it }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the caller hears back exactly once", 1, results.size)
        return results.single()
    }

    private val failed get() = Tasks.forException<Void>(
        FirebaseFirestoreException("x", FirebaseFirestoreException.Code.UNAVAILABLE))

    private val partial = "Часть записей могла сохраниться. Повторите импорт того же файла: " +
        "записи с теми же идентификаторами будут обновлены. "

    @Test fun aSignedOutUserCannotImport() {
        `when`(auth.currentUser).thenReturn(null)
        assertEquals("Войдите в тот же аккаунт Google перед изменением портфеля.", import(listOf(purchase("a"))))
        assertEquals(0, batches.size)
    }

    @Test fun theWholeFileIsCheckedBeforeAnyWrite() {
        assertEquals("В файле отсутствует список покупок, активов или операций с балансом.", import(null))
        assertEquals("В файле отсутствует список покупок, активов или операций с балансом.",
            import(emptyList(), null))
        assertEquals("В файле повторяются идентификаторы покупок.", import(listOf(purchase("a"), purchase("a"))))
        assertEquals("В файле повторяются идентификаторы активов.",
            import(emptyList(), listOf(asset("t"), asset("t"))))
        assertEquals("В файле повторяются идентификаторы операций с балансом.",
            import(emptyList(), emptyList(), listOf(fee("f"), fee("f"))))
        assertEquals("Некорректный идентификатор покупки.", import(listOf(purchase("a"), purchase("bad id"))))
        assertEquals("Некорректный идентификатор операции с балансом.",
            import(emptyList(), emptyList(), listOf(fee("a/b"))))
        assertEquals("Количество должно быть больше нуля и не превышать 10¹⁵.",
            import(listOf(Portfolio.Purchase("p", "bitcoin", 0.0, 10.0, "2024-01-01", 0.0))))
        assertEquals("nothing was written", 0, batches.size)
    }

    @Test fun anEmptyFileWritesNothing() {
        assertEquals(null, import(emptyList()))
        assertEquals(0, batches.size)
    }

    @Test fun writesGoInBatchesOfTwoHundredAssetsFirst() {
        val assets = (1..50).map { asset("t$it") }
        val purchases = (1..300).map { purchase("p$it") }
        val operations = (1..100).map { fee("f$it") }
        assertEquals(null, import(purchases, assets, operations))
        assertEquals(listOf(200, 200, 50), committed.map { it.size })
        val all = committed.flatten()
        assertEquals(assets.map { "assets/" + it.id } + purchases.map { "purchases/" + it.id } +
            operations.map { "balanceOperations/" + it.id }, all)
    }

    @Test fun exactlyTwoHundredIsOneBatch() {
        assertEquals(null, import((1..200).map { purchase("p$it") }))
        assertEquals(listOf(200), committed.map { it.size })
    }

    /** Tasks.whenAll wraps the failure; the user still reads the Firestore reason (until 3z12: the general one). */
    @Test fun aFailedSingleBatchGivesTheRealReason() {
        commits += failed
        assertEquals("Нет связи с облаком. Изменения на телефоне ожидают синхронизации.",
            import(listOf(purchase("a"))))
    }

    @Test fun aFailureAcrossSeveralBatchesSaysPartOfItMayBeSaved() {
        commits += Tasks.forResult<Void>(null)
        commits += failed
        assertEquals(partial + "Нет связи с облаком. Изменения на телефоне ожидают синхронизации.",
            import((1..201).map { purchase("p$it") }))
    }

    @Test fun aBreakWhilePreparingAfterTheFirstBatchAlsoSaysSo() {
        failSetAt = 250
        assertEquals(partial + "Не удалось подготовить покупку. Проверьте введённые данные.",
            import((1..300).map { purchase("p$it") }))
        failSetAt = 10
        batches.clear()
        committed.clear()
        assertEquals("Не удалось подготовить покупку. Проверьте введённые данные.",
            import((1..300).map { purchase("p$it") }))
    }

    @Test fun signingOutBeforeTheServerAnswersIsReported() {
        val pending = com.google.android.gms.tasks.TaskCompletionSource<Void>()
        commits += pending.task
        results.clear()
        repository.importPortfolio(listOf(purchase("a")), emptyList(), emptyList()) { results += it }
        `when`(auth.currentUser).thenReturn(null)
        pending.setResult(null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Аккаунт изменился. Проверьте сохранение после повторного входа."), results)
    }

    @Test fun theLegacyImportWritesOnlyPurchases() {
        results.clear()
        repository.importPurchases(listOf(purchase("a"), purchase("b"))) { results += it }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<String?>(null), results)
        assertEquals(listOf(listOf("purchases/a", "purchases/b")), committed)
    }
}
