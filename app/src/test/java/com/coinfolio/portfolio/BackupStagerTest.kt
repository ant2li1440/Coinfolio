package com.coinfolio.portfolio

import android.os.Looper
import com.coinfolio.portfolio.data.BackupJson
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The local backup gets the ledger once per confirmed change and each edit once Firestore shows it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BackupStagerTest {
    private class Archive : BackupStager.Archive {
        val snapshots = mutableListOf<BackupJson>()
        val edits = mutableListOf<Pair<String, Portfolio.Purchase?>>()
        val failures = mutableListOf<Runnable>()
        override fun stage(snapshot: BackupJson, onFailure: Runnable) {
            snapshots += snapshot
            failures += onFailure
        }
        override fun stagePurchase(purchase: Portfolio.Purchase?, id: String, firstSnapshot: BackupJson) {
            edits += id to purchase
        }
    }

    private var ready = true
    private var confirmed = true
    private val buys = mutableListOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val stager = BackupStager(MainTimers(CoroutineScope(SupervisorJob())), object : BackupStager.Host {
        override fun ready() = ready
        override fun confirmed() = confirmed
        override fun purchases() = buys
        override fun assets() = emptyList<Portfolio.Asset>()
        override fun operations() = emptyList<Portfolio.BalanceOperation>()
    })
    private val archive = Archive()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass() {
        stager.queue()
        idle()
    }

    @Test fun aConfirmedChangeIsStagedOnceAndBurstsMakeOnePass() {
        stager.open(archive)
        stager.changed()
        stager.queue()
        stager.queue()
        idle()
        assertEquals(1, archive.snapshots.size)
        assertEquals("p1", archive.snapshots.single().purchases.single().id)
        pass()
        assertEquals("The same revision is not staged twice", 1, archive.snapshots.size)
        stager.changed()
        pass()
        assertEquals(2, archive.snapshots.size)
    }

    @Test fun nothingIsStagedUnconfirmedNotReadyOrWithoutAnArchive() {
        stager.changed()
        pass()
        stager.open(archive)
        confirmed = false
        pass()
        confirmed = true
        ready = false
        pass()
        assertTrue(archive.snapshots.isEmpty())
        ready = true
        pass()
        assertEquals(1, archive.snapshots.size)
    }

    @Test fun aFailedWriteIsRetriedWithTheNextPass() {
        stager.open(archive)
        pass()
        archive.failures.single().run() // the archive's background thread
        idle()
        pass()
        assertEquals(2, archive.snapshots.size)
    }

    @Test fun anEditIsStagedWhenFirestoreShowsItEvenBeforeTheLedgerIsConfirmed() {
        stager.open(archive)
        confirmed = false
        val edited = Portfolio.Purchase("p1", "bitcoin", .6, 60000.0, "2025-10-01", 36000.0)
        stager.requestSave(edited)
        stager.requestDelete("p2")
        buys += Portfolio.Purchase("p2", "ethereum", 1.0, 3000.0, "2025-10-01", 3000.0)
        pass()
        assertTrue("Neither edit is visible yet", archive.edits.isEmpty())
        buys[0] = edited
        buys.removeAt(1)
        pass()
        assertEquals(listOf<Pair<String, Portfolio.Purchase?>>("p1" to edited, "p2" to null), archive.edits)
        assertTrue(archive.snapshots.isEmpty())
        pass()
        assertEquals("Each edit is staged once", 2, archive.edits.size)
    }

    /**
     * An edit that changes only what the purchase was paid in waits for Firestore to show it too: 0.5 BTC for
     * €24,000 at $1.25 a euro comes to the same $60,000 a coin and $30,000 paid as the purchase in USD.
     */
    @Test fun anEditOfTheDealAloneIsStagedOnlyWhenFirestoreShowsIt() {
        stager.open(archive)
        confirmed = false
        val inEuros = Portfolio.Purchase("p1", "bitcoin", .5, "2025-10-01", Deal("EUR", 48000.0, 24000.0, 1.25))
        assertEquals(listOf(buys[0].price, buys[0].invested), listOf(inEuros.price, inEuros.invested))
        stager.requestSave(inEuros)
        pass()
        assertTrue("Firestore still shows it in USD", archive.edits.isEmpty())
        buys[0] = inEuros
        pass()
        assertEquals(listOf<Pair<String, Portfolio.Purchase?>>("p1" to inEuros), archive.edits)
    }

    /** Two deals are the same purchase only with the same currency, price, amount and rate. */
    @Test fun purchasesInAnotherCurrencyAreTheSameOnlyWithTheSameDeal() {
        fun bought(deal: Deal) = Portfolio.Purchase("p1", "bitcoin", .5, "2025-10-01", deal)
        val inEuros = bought(Deal("EUR", 48000.0, 24000.0, 1.25))
        assertTrue(BackupStager.samePurchase(inEuros, bought(Deal("EUR", 48000.0, 24000.0, 1.25))))
        val others = listOf(
            Deal("GBP", 48000.0, 24000.0, 1.25),
            Deal("EUR", 48000.5, 24000.0, 1.25),
            Deal("EUR", 48000.0, 24000.5, 1.25),
            Deal("EUR", 48000.0, 24000.0, 1.26),
        )
        for (deal in others) {
            val said = "${deal.currency} ${deal.price} ${deal.amount} ${deal.usdRate}"
            assertFalse(said, BackupStager.samePurchase(inEuros, bought(deal)))
        }
        assertFalse("In USD", BackupStager.samePurchase(inEuros, buys[0]))
    }

    @Test fun anotherAccountDropsQueuedWorkEditsAndLateFailures() {
        stager.open(archive)
        pass()
        val late = archive.failures.single()
        stager.requestSave(Portfolio.Purchase("x", "bitcoin", 1.0, 1.0, "2025-10-01", 1.0))
        stager.queue()
        val next = Archive()
        stager.open(next)
        idle()
        assertTrue("The queued pass and the edit are dropped", next.snapshots.isEmpty() && next.edits.isEmpty())
        pass()
        assertEquals(1, next.snapshots.size)
        assertEquals(1, archive.snapshots.size)
        late.run()
        idle()
        pass()
        assertEquals("A failure from the old archive does not restage", 1, next.snapshots.size)
        assertFalse(BackupStager.samePurchase(buys[0], null))
    }
}
