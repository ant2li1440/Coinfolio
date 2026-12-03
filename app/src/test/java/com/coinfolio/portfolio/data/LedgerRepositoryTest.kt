package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerRepositoryTest {
    /** Hands the observer to the test instead of Firestore. */
    class FakeSource : LedgerSource {
        var observer: CloudRepository.Observer? = null
        var stopped = false
        override fun start(observer: CloudRepository.Observer) { this.observer = observer }
        override fun stop() { stopped = true; observer = null }
    }

    private val buy = Portfolio.Purchase("p1", "bitcoin", .5, 40000.0, "2024-01-10", 20100.0)
    private val fee = Portfolio.BalanceOperation("f1", "bitcoin", "fee", -.002, "2024-04-01", "")

    @Test fun emptyUntilEverySectionArrives() {
        val source = FakeSource()
        val ledger = LedgerRepository("uid", null, source)
        ledger.start()
        assertFalse(ledger.state.value.ready)
        source.observer!!.onData(listOf(buy), true, false)
        source.observer!!.onAssets(emptyList(), true, false)
        assertFalse(ledger.state.value.ready)
        source.observer!!.onBalanceOperations(listOf(fee), false, false)
        val s = ledger.state.value
        assertTrue(s.ready)
        assertEquals(listOf(buy), s.purchases.rows)
        assertTrue(s.purchases.fromCache)
        assertEquals(listOf(fee), s.operations.rows)
        assertFalse(s.operations.fromCache)
        assertEquals("uid", s.uid)
        assertNull(s.book)
    }

    @Test fun flagOnlySnapshotIsStillAnUpdateWithTheSameRows() {
        val source = FakeSource()
        val ledger = LedgerRepository("uid", "book1", source)
        ledger.start()
        val rows = listOf(buy)
        source.observer!!.onData(rows, false, true)
        val first = ledger.state.value.purchases
        source.observer!!.onData(rows, false, false)
        val second = ledger.state.value.purchases
        assertEquals(first.revision + 1, second.revision)
        assertSame(first.rows, second.rows)
        assertTrue(first.pendingWrites)
        assertFalse(second.pendingWrites)
    }

    @Test fun errorsStayUntilTheNextSnapshot() {
        val source = FakeSource()
        val ledger = LedgerRepository("uid", null, source)
        ledger.start()
        source.observer!!.onError("Нет доступа")
        source.observer!!.onAssetsError("Ошибка монет")
        source.observer!!.onBalanceOperationsError("Ошибка операций")
        val s = ledger.state.value
        assertEquals("Нет доступа", s.purchases.error)
        assertEquals("Ошибка монет", s.assets.error)
        assertEquals("Ошибка операций", s.operations.error)
        assertEquals(0, s.purchases.revision)
        source.observer!!.onData(listOf(buy), false, false)
        assertNull(ledger.state.value.purchases.error)
        assertEquals("Ошибка монет", ledger.state.value.assets.error)
    }

    @Test fun booksAndOtherAssetsAndStop() {
        val source = FakeSource()
        val ledger = LedgerRepository("uid", null, source)
        ledger.start()
        assertNull(ledger.state.value.books)
        source.observer!!.onBooks(listOf(CloudRepository.Book("b1", "Долгосрок")), false)
        source.observer!!.onOtherAssets(listOf(Portfolio.OtherAsset("o1", "Золото", 4200.0, "USD")), false, false)
        assertEquals("Долгосрок", ledger.state.value.books!!.single().name)
        assertFalse(ledger.state.value.booksFromCache)
        assertEquals("Золото", ledger.state.value.otherAssets.single().name)
        ledger.stop()
        assertTrue(source.stopped)
    }
}
