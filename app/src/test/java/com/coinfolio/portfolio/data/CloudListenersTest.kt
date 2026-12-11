package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * How CloudRepository.start turns Firestore snapshots into lists for the screen: order, broken
 * records, cached parsing, errors per collection, sign-out and stale listeners.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CloudListenersTest {
    private val auth = mock(FirebaseAuth::class.java)
    private val user = mock(FirebaseUser::class.java)
    private val listeners = HashMap<String, EventListener<QuerySnapshot>>()
    private val registrations = HashMap<String, ListenerRegistration>()
    private val events = mutableListOf<String>()
    private lateinit var repository: CloudRepository

    private val observer = object : CloudRepository.Observer {
        override fun onData(purchases: List<Portfolio.Purchase>, fromCache: Boolean, pendingWrites: Boolean) {
            events += "data ${purchases.map { it.id }} $fromCache $pendingWrites"
            lastPurchases = purchases
        }
        override fun onError(message: String) { events += "error $message" }
        override fun onAssets(assets: List<Portfolio.Asset>, fromCache: Boolean, pendingWrites: Boolean) {
            events += "assets ${assets.map { it.id }} $fromCache $pendingWrites"
        }
        override fun onAssetsError(message: String) { events += "assetsError $message" }
        override fun onBalanceOperations(
            operations: List<Portfolio.BalanceOperation>, fromCache: Boolean, pendingWrites: Boolean,
        ) { events += "operations ${operations.map { it.id }} $fromCache $pendingWrites" }
        override fun onBalanceOperationsError(message: String) { events += "operationsError $message" }
        override fun onOtherAssets(assets: List<Portfolio.OtherAsset>, fromCache: Boolean, pendingWrites: Boolean) {
            events += "others ${assets.map { it.id }} $fromCache $pendingWrites"
        }
        override fun onBooks(books: List<CloudRepository.Book>, fromCache: Boolean) {
            events += "books ${books.map { it.id + (if (it.archived) "*" else "") }} $fromCache"
        }
    }
    private var lastPurchases: List<Portfolio.Purchase>? = null

    private fun collection(name: String): CollectionReference {
        val collection = mock(CollectionReference::class.java)
        val registration = mock(ListenerRegistration::class.java)
        registrations[name] = registration
        `when`(collection.addSnapshotListener(any(MetadataChanges::class.java), any())).thenAnswer {
            listeners[name] = it.getArgument(1)
            registration
        }
        return collection
    }

    @Before fun start() {
        AppLanguage.use(false) // the texts in Russian, the app's own language: a test application starts in en-US
        `when`(user.uid).thenReturn("u1")
        `when`(auth.currentUser).thenReturn(user)
        val database = mock(FirebaseFirestore::class.java)
        val users = mock(CollectionReference::class.java)
        val home = mock(DocumentReference::class.java)
        `when`(database.collection("users")).thenReturn(users)
        `when`(users.document("u1")).thenReturn(home)
        for (name in listOf("portfolios", "purchases", "assets", "balanceOperations", "otherAssets")) {
            val collection = collection(name)
            `when`(home.collection(name)).thenReturn(collection)
        }
        repository = CloudRepository("u1", auth, database)
        repository.start(observer)
    }

    private fun document(id: String, vararg fields: Pair<String, Any?>): DocumentSnapshot {
        val map = mapOf(*fields)
        val document = mock(DocumentSnapshot::class.java)
        `when`(document.id).thenReturn(id)
        `when`(document.get(anyString())).thenAnswer { map[it.getArgument(0)] }
        `when`(document.contains(anyString())).thenAnswer { map.containsKey(it.getArgument<String>(0)) }
        return document
    }

    private fun snapshot(
        documents: List<DocumentSnapshot>, changed: Boolean = true, cache: Boolean = false, pending: Boolean = false,
    ): QuerySnapshot {
        val snapshot = mock(QuerySnapshot::class.java)
        val metadata = mock(SnapshotMetadata::class.java)
        `when`(metadata.isFromCache).thenReturn(cache)
        `when`(metadata.hasPendingWrites()).thenReturn(pending)
        `when`(snapshot.metadata).thenReturn(metadata)
        `when`(snapshot.documents).thenReturn(documents)
        `when`(snapshot.getDocumentChanges(MetadataChanges.EXCLUDE))
            .thenReturn(if (changed) listOf(mock(DocumentChange::class.java)) else emptyList())
        return snapshot
    }

    private fun send(name: String, snapshot: QuerySnapshot?, error: FirebaseFirestoreException? = null) {
        listeners.getValue(name).onEvent(snapshot, error)
    }

    private fun purchase(id: String, date: String) =
        document(id, "coin" to "bitcoin", "quantity" to 1.0, "price" to 10.0, "date" to date, "invested" to 10.0)

    private fun operation(id: String, date: String, type: String = "fee") = document(id, "coin" to "bitcoin",
        "type" to type, "quantity" to -0.1, "date" to date, "note" to "", "price" to 5.0, "proceeds" to 0.5)

    @Test fun allFiveCollectionsAreFollowed() {
        assertEquals(setOf("portfolios", "purchases", "assets", "balanceOperations", "otherAssets"), listeners.keys)
    }

    @Test fun purchasesComeNewestFirstAndBrokenOnesAreCounted() {
        send("purchases", snapshot(listOf(purchase("b", "2024-01-01"), purchase("a", "2024-01-01"),
            purchase("c", "2024-03-01"), document("bad", "coin" to "bitcoin")), cache = true, pending = true))
        assertEquals(listOf("data [c, a, b] true true",
            "error Некорректных записей в базе: 1. Они не включены в расчёт; исходные записи не изменены."), events)
    }

    @Test fun theErrorsAreInTheAppsLanguage() {
        AppLanguage.use(true)
        try {
            send("purchases", snapshot(listOf(purchase("a", "2024-01-01"), document("bad", "coin" to "bitcoin"))))
            `when`(auth.currentUser).thenReturn(null)
            send("balanceOperations", snapshot(emptyList()))
        } finally {
            AppLanguage.use(false)
        }
        assertEquals(
            listOf(
                "Invalid records in the database: 1. They are left out of the calculation; the original records " +
                    "are unchanged.",
                "The account changed. Sign in again.",
            ),
            events.filter { it.startsWith("error ") }.map { it.removePrefix("error ") },
        )
    }

    @Test fun aSnapshotWithoutDocumentChangesReusesTheParsedList() {
        send("purchases", snapshot(listOf(purchase("a", "2024-01-01"))))
        val first = lastPurchases
        send("purchases", snapshot(emptyList(), changed = false, cache = true))
        assertSame(first, lastPurchases)
        assertEquals("data [a] true false", events.last())
        send("purchases", snapshot(emptyList(), changed = true))
        assertEquals("data [] false false", events.last())
    }

    @Test fun assetsComeBySymbolAndTheirErrorsGoToTheAssetChannel() {
        send("assets", snapshot(listOf(document("z", "name" to "Zed", "symbol" to "aaa"),
            document("y", "name" to "Yo", "symbol" to "AAA"), document("x", "name" to "X", "symbol" to "B"),
            document("bad", "name" to "Bad"))))
        assertEquals(listOf("assets [y, z, x] false false",
            "assetsError Некорректных дополнительных активов в базе: 1. Их описания не загружены; исходные записи " +
                "не изменены."), events)
    }

    @Test fun operationsComeNewestFirstAndTheirErrorsGoToTheOperationChannel() {
        send("balanceOperations", snapshot(listOf(operation("b", "2024-01-01"), operation("c", "2024-02-01"),
            operation("a", "2024-01-01"), operation("bad", "2024-01-01", "sale").also {
                `when`(it.get("proceeds")).thenReturn(null)
            })))
        assertEquals(listOf("operations [c, a, b] false false",
            "operationsError Некорректных операций с балансом в базе: 1. Они не включены в расчёт; исходные " +
                "записи не изменены."), events)
    }

    @Test fun eachCollectionReportsItsOwnReadError() {
        val denied = FirebaseFirestoreException("x", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        send("purchases", null, denied)
        send("assets", null, FirebaseFirestoreException("x", FirebaseFirestoreException.Code.UNAVAILABLE))
        send("balanceOperations", null, FirebaseFirestoreException("x", FirebaseFirestoreException.Code.INTERNAL))
        assertEquals(listOf(
            "error Нет доступа к базе. Проверьте правила Firestore и аккаунт Google.",
            "assetsError Нет связи с облаком. Изменения на телефоне ожидают синхронизации.",
            "operationsError Не удалось синхронизировать портфель. Проверьте подключение и повторите попытку.",
        ), events)
        send("purchases", null)
        assertEquals("a missing snapshot is ignored", 3, events.size)
    }

    @Test fun booksAndOtherAssetsSkipBrokenRecordsAndIgnoreErrors() {
        send("portfolios", snapshot(listOf(document("b2", "name" to "beta", "archived" to true),
            document("b1", "name" to "Alpha"), document("bad id", "name" to "Bad"), document("b3")), cache = true))
        send("otherAssets", snapshot(listOf(document("o2", "name" to "Вклад", "value" to 100L, "currency" to "RUB"),
            document("o1", "name" to "Авто", "value" to 5.5, "currency" to "USD"),
            document("o3", "name" to "Нет валюты", "value" to 1.0))))
        send("portfolios", null, FirebaseFirestoreException("x", FirebaseFirestoreException.Code.INTERNAL))
        send("otherAssets", null, FirebaseFirestoreException("x", FirebaseFirestoreException.Code.INTERNAL))
        assertEquals(listOf("books [b1, b2*] true", "others [o1, o2] false false"), events)
    }

    @Test fun signingOutClearsEveryListAndStopsListening() {
        `when`(auth.currentUser).thenReturn(null)
        send("assets", snapshot(emptyList()))
        assertEquals(listOf("data [] true false", "assets [] true false", "operations [] true false",
            "error Аккаунт изменился. Войдите снова."), events)
        for (name in listeners.keys) verify(registrations.getValue(name)).remove()
        events.clear()
        send("purchases", snapshot(listOf(purchase("a", "2024-01-01"))))
        send("portfolios", snapshot(listOf(document("b1", "name" to "A"))))
        assertTrue("a stopped listener reports nothing", events.isEmpty())
    }

    @Test fun anotherAccountCountsAsSignedOut() {
        val other = mock(FirebaseUser::class.java)
        `when`(other.uid).thenReturn("u2")
        `when`(auth.currentUser).thenReturn(other)
        send("balanceOperations", snapshot(emptyList()))
        assertEquals("error Аккаунт изменился. Войдите снова.", events.last())
        assertEquals(4, events.size)
    }

    @Test fun theAuthListenerClearsTheListsWhenTheUserSignsOut() {
        val captor = org.mockito.ArgumentCaptor.forClass(FirebaseAuth.AuthStateListener::class.java)
        verify(auth).addAuthStateListener(captor.capture())
        captor.value.onAuthStateChanged(auth)
        assertTrue("still signed in: nothing happens", events.isEmpty())
        `when`(auth.currentUser).thenReturn(null)
        captor.value.onAuthStateChanged(auth)
        assertEquals(listOf("data [] true false", "assets [] true false", "operations [] true false",
            "error Аккаунт изменился. Войдите снова."), events)
        verify(auth).removeAuthStateListener(captor.value)
    }

    @Test fun startingAgainIgnoresTheOldListeners() {
        val old = listeners.getValue("purchases")
        repository.start(observer)
        old.onEvent(snapshot(listOf(purchase("a", "2024-01-01"))), null)
        assertTrue(events.isEmpty())
        send("purchases", snapshot(listOf(purchase("a", "2024-01-01"))))
        assertEquals(listOf("data [a] false false"), events)
    }

    private fun authListener(): FirebaseAuth.AuthStateListener {
        val captor = org.mockito.ArgumentCaptor.forClass(FirebaseAuth.AuthStateListener::class.java)
        verify(auth).addAuthStateListener(captor.capture())
        return captor.value
    }

    @Test fun stoppingRemovesEveryListenerOnceAndSilencesThem() {
        val account = authListener()
        repository.stop()
        repository.stop()
        for (name in listeners.keys) verify(registrations.getValue(name)).remove()
        verify(auth).removeAuthStateListener(account)
        `when`(auth.currentUser).thenReturn(null)
        account.onAuthStateChanged(auth)
        for (name in listeners.keys) send(name, snapshot(emptyList()))
        assertTrue("a stopped repository says nothing, not even that the account changed", events.isEmpty())
    }

    @Test fun startingAgainRemovesTheOldListenersFirst() {
        repository.start(observer)
        for (name in listeners.keys) verify(registrations.getValue(name)).remove()
    }

    @Test fun brokenRecordsAreCountedAgainWithEverySnapshot() {
        send("purchases", snapshot(listOf(purchase("a", "2024-01-01"), document("bad"))))
        send("purchases", snapshot(emptyList(), changed = false, pending = true))
        val broken = "error Некорректных записей в базе: 1. Они не включены в расчёт; исходные записи не изменены."
        assertEquals(listOf("data [a] false false", broken, "data [a] false true", broken), events)
    }

    @Test fun theFirstSnapshotIsReadEvenWithoutDocumentChanges() {
        send("purchases", snapshot(listOf(purchase("a", "2024-01-01")), changed = false, cache = true))
        send("assets", snapshot(listOf(document("t", "name" to "T", "symbol" to "T")), changed = false))
        send("balanceOperations", snapshot(listOf(operation("f", "2024-01-01")), changed = false))
        assertEquals(listOf("data [a] true false", "assets [t] false false", "operations [f] false false"), events)
    }

    @Test fun otherAssetsComeByNameIgnoringCaseAndLeaveOutWrongValues() {
        send("otherAssets", snapshot(listOf(
            document("o1", "name" to "Banana", "value" to 1.0, "currency" to "USD"),
            document("o2", "name" to "apple", "value" to 0L, "currency" to "EUR"),
            document("o3", "name" to "Долг", "value" to -1.0, "currency" to "USD"),
            document("o4", "name" to "Текст", "value" to "5", "currency" to "USD"),
            document("o5", "name" to "Фунты", "value" to 5.0, "currency" to "GBP"),
            document("o 6", "name" to "Пробел", "value" to 5.0, "currency" to "USD"),
            document("o7", "name" to " ", "value" to 5.0, "currency" to "USD"),
        ), pending = true))
        assertEquals(listOf("others [o2, o1] false true"), events)
    }

    @Test fun portfoliosAndOtherAssetsWaitQuietlyWhileSignedOut() {
        `when`(auth.currentUser).thenReturn(null)
        send("portfolios", snapshot(listOf(document("b1", "name" to "A"))))
        send("otherAssets", snapshot(listOf(document("o1", "name" to "A", "value" to 1.0, "currency" to "USD"))))
        assertTrue(events.isEmpty())
        for (name in listeners.keys) verify(registrations.getValue(name), never()).remove()
    }

    @Test fun aReadErrorAfterSigningOutCountsAsSigningOut() {
        `when`(auth.currentUser).thenReturn(null)
        send("purchases", null, FirebaseFirestoreException("x", FirebaseFirestoreException.Code.PERMISSION_DENIED))
        assertEquals(listOf("data [] true false", "assets [] true false", "operations [] true false",
            "error Аккаунт изменился. Войдите снова."), events)
    }

    @Test fun afterStartingAgainTheOldPortfolioOtherAssetAndAccountListenersSayNothing() {
        val books = listeners.getValue("portfolios")
        val others = listeners.getValue("otherAssets")
        val account = authListener()
        repository.start(observer)
        books.onEvent(snapshot(listOf(document("b1", "name" to "A"))), null)
        others.onEvent(snapshot(listOf(document("o1", "name" to "A", "value" to 1.0, "currency" to "USD"))), null)
        `when`(auth.currentUser).thenReturn(null)
        account.onAuthStateChanged(auth)
        books.onEvent(snapshot(emptyList()), null)
        assertTrue(events.isEmpty())
    }

    @Test fun startingSignedOutOnlyReportsTheError() {
        `when`(auth.currentUser).thenReturn(null)
        listeners.clear()
        repository.start(observer)
        assertEquals(listOf("error Войдите в аккаунт Google для доступа к портфелю."), events)
        assertTrue(listeners.isEmpty())
    }
}
