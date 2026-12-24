package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.CloudRepository
import com.coinfolio.portfolio.data.LedgerSection
import com.coinfolio.portfolio.data.LedgerState
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.settings.Tone
import java.util.function.BooleanSupplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * How cloud snapshots reach the shared lists, the sync line, and how writes are counted. The sync line is said in
 * Russian, the app's own language, unless a test says otherwise (a test application starts in Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LedgerSyncTest {
    @Before fun russian() = AppLanguage.use(false)

    private val purchases = mutableListOf<Portfolio.Purchase>()
    private val operations = mutableListOf<Portfolio.BalanceOperation>()
    private val assets = LinkedHashMap<String, Portfolio.Asset>()
    private val others = mutableListOf<Portfolio.OtherAsset>()
    private val books = mutableListOf<CloudRepository.Book>()
    private var activeBook: String? = null
    private var opened = "none"

    /** Each list of portfolios the server told of. */
    private val known = mutableListOf<List<String>>()
    private val snapshots = mutableListOf<Pair<Boolean, Boolean>>()
    private val toasts = mutableListOf<String>()
    private var renders = 0
    private var requested = 0
    private var invalidated = 0
    private var written = 0
    private var sameSession = true

    private val sync = LedgerSync(purchases, operations, assets, others, books, object : LedgerSync.Host {
        override fun activeBook() = activeBook
        override fun openBook(id: String?) { opened = id ?: "main" }
        override fun booksKnown(ids: List<String>) { known += ids }
        override fun onHome() = true
        override fun render() { renders++ }
        override fun requestRender() { requested++ }
        override fun snapshot(contents: Boolean, anyChange: Boolean) { snapshots += contents to anyChange }
        override fun invalidateHistory() { invalidated++ }
        override fun statusChanged() {}
        override fun written() { written++ }
        override fun session() = BooleanSupplier { sameSession }
        override fun toast(message: String) { toasts += message }
        override fun privateMessage(message: String) = message
        override fun text(id: Int, vararg args: Any) = Texts.get(RuntimeEnvironment.getApplication(), id, *args)
    })

    private val btc = Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0)
    private val fee = Portfolio.BalanceOperation("f1", "bitcoin", "fee", -.001, "2025-10-02", "")
    private val empty = LedgerState("u1", null)

    private val buys = listOf(btc)
    private val fees = listOf(fee)
    private val coins = emptyList<Portfolio.Asset>()

    private fun loaded(cached: Boolean = false, revision: Int = 1) = empty.copy(
        purchases = LedgerSection(buys, true, cached, false, null, revision),
        assets = LedgerSection(coins, true, cached, false, null, revision),
        operations = LedgerSection(fees, true, cached, false, null, revision),
        otherAssets = listOf(Portfolio.OtherAsset("o1", "Вклад", 1000.0, "USD")),
    )

    @Test fun snapshotsFillTheListsAndTheSyncLine() {
        assertFalse(sync.ready())
        assertEquals("◷ Загружаем портфель…", sync.status(false).line)
        sync.apply(empty, loaded(cached = true))
        assertEquals(listOf(btc), purchases)
        assertEquals(listOf(fee), operations)
        assertEquals(1, others.size)
        assertEquals(listOf(true to true), snapshots)
        assertTrue(sync.ready())
        assertFalse("Still from the device cache", sync.confirmed())
        assertEquals("◷ Подключаемся…", sync.status(false).line)
        // The server confirms the same rows: only the sync flags change.
        sync.apply(loaded(cached = true), loaded(revision = 2))
        assertEquals(listOf(true to true, false to false), snapshots)
        assertTrue(sync.confirmed())
        assertEquals(Tone.POSITIVE, sync.status(false).tone)
        assertEquals("✓ Синхронизировано", sync.status(false).line)
    }

    @Test fun theSyncLineIsInTheAppsLanguage() {
        AppLanguage.use(true)
        assertEquals("◷ Loading portfolio…", sync.status(false).line)
        sync.apply(empty, loaded(cached = true))
        assertEquals("◷ Connecting…", sync.status(false).line)
        sync.apply(loaded(cached = true), loaded(revision = 2))
        assertEquals("✓ Synced", sync.status(false).line)
        sync.apply(loaded(), loaded().copy(operations = loaded().operations.copy(error = "PERMISSION_DENIED")))
        assertEquals("Cloud error: PERMISSION_DENIED", sync.status(false).line)
        assertEquals("Cloud error. Check the connection and data access.", sync.status(true).line)
    }

    @Test fun readErrorsAreShownAndHiddenAmountsSayNothingAboutTheData() {
        sync.apply(empty, loaded())
        sync.apply(loaded(), loaded().copy(operations = loaded().operations.copy(error = "PERMISSION_DENIED")))
        assertTrue(sync.readFailed())
        assertFalse(sync.ready())
        assertEquals(1, renders)
        assertEquals("Ошибка облака: PERMISSION_DENIED", sync.status(false).line)
        assertEquals("Ошибка облака. Проверьте подключение и доступ к данным.", sync.status(true).line)
        assertEquals(Tone.NEGATIVE, sync.status(false).tone)
        sync.reset()
        assertTrue(purchases.isEmpty())
        assertFalse(sync.readFailed())
        assertTrue(sync.needsStatus())
    }

    @Test fun writesAreCountedUntilTheServerAnswers() {
        sync.apply(empty, loaded())
        val repository = mock(CloudRepository::class.java)
        var answer: CloudRepository.Completion? = null
        sync.operation(repository) { answer = it }
        assertEquals(1, invalidated)
        assertTrue(sync.saving())
        assertEquals("◷ Сохраняем…", sync.status(false).line)
        answer!!.done("network")
        assertFalse(sync.saving())
        assertFalse(sync.exportReady())
        assertTrue(sync.failed())
        assertEquals(listOf("Не удалось сохранить: network"), toasts)
        assertEquals(1, written)
        sync.operation(null) { error("No account, no write") }
        sync.operation(repository) { throw IllegalStateException("offline") }
        assertFalse(sync.saving())
        assertEquals("Ошибка: offline", toasts.last())
        sameSession = false
        sync.operation(repository) { answer = it }
        answer!!.done(null)
        assertTrue("An answer for another account is ignored", sync.saving())
    }

    @Test fun deletedPortfolioReturnsToTheMainOne() {
        activeBook = "b2"
        sync.apply(empty, empty.copy(books = listOf(CloudRepository.Book("b2", "Второй")), booksFromCache = false))
        assertEquals("none", opened)
        val first = empty.copy(books = listOf(CloudRepository.Book("b2", "Второй")))
        sync.apply(first, empty.copy(books = listOf(CloudRepository.Book("b3", "Третий")), booksFromCache = false))
        assertEquals("main", opened)
        assertEquals(listOf("b3"), books.map { it.id })
        activeBook = null
        opened = "none"
        sync.apply(first, empty.copy(books = emptyList(), booksFromCache = true))
        assertEquals("The main portfolio always exists", "none", opened)
    }

    /** Which portfolios there are is told as the server has them, archived ones too; never from the phone's copy. */
    @Test fun theServersPortfoliosAreToldAndTheCachedOnesAreNot() {
        val second = CloudRepository.Book("b2", "Второй")
        val third = CloudRepository.Book("b3", "Третий", true)
        sync.apply(empty, empty.copy(books = listOf(second), booksFromCache = true))
        assertEquals("The phone's copy may be old", emptyList<List<String>>(), known)
        val cached = empty.copy(books = listOf(second), booksFromCache = true)
        sync.apply(cached, empty.copy(books = listOf(second, third), booksFromCache = false))
        assertEquals(listOf(listOf("b2", "b3")), known)
        val both = empty.copy(books = listOf(second, third))
        sync.apply(both, empty.copy(books = emptyList(), booksFromCache = false))
        assertEquals("Each deleted: none is left", listOf(listOf("b2", "b3"), emptyList()), known)
    }
}
