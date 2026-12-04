package com.coinfolio.portfolio

import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.function.BooleanSupplier

/** The balance history on the device: what a fresh quote records, and starting a history again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BalanceRecorderTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var changes = 0
    private var sameSession = true
    private val uid = "recorder-test-" + System.nanoTime()
    private val recorder = BalanceRecorder(activity, object : BalanceRecorder.Host {
        override fun uid() = uid
        override fun storeKey(uid: String) = uid
        override fun session() = BooleanSupplier { sameSession }
        override fun backups(): LocalBackups? = null
        override fun changed() { changes++ }
    })
    private val buys = listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))
    private val quotes = mapOf("bitcoin" to 68400.0)
    private val snapshot = PortfolioAnalytics.calculate(Portfolio.holdings(buys), quotes, emptyMap())

    private fun awaitChange(before: Int) {
        var waited = 0
        while (changes == before && waited++ < 500) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("The worker answered", changes > before)
    }

    @Test fun freshQuoteRecordsThePortfolioAndTheCoin() {
        recorder.open(uid)
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        val before = changes
        recorder.save(snapshot, quotes, setOf("bitcoin"), 1_770_000_000_000L, true)
        awaitChange(before)
        assertEquals(1, recorder.records().size)
        assertEquals(34200.0, recorder.records()[0].totalValue, 0.0)
        assertEquals(30000.0, recorder.records()[0].invested, 0.0)
        assertNull(recorder.warning())
        val coin = recorder.forAsset("bitcoin")!!
        assertEquals(listOf(34200.0), coin.records.map { it.totalValue })

        // A quote that does not match the valued snapshot is not written for the coin (one record per day).
        val next = changes
        recorder.save(snapshot, mapOf("bitcoin" to 70000.0), setOf("bitcoin"), 1_770_086_400_000L, true)
        awaitChange(next)
        assertEquals(1, coin.records.size)
        assertEquals(2, recorder.records().size)

        // Without trusted quotes only coins are recorded.
        val third = changes
        recorder.save(snapshot, quotes, setOf("bitcoin"), 1_770_172_800_000L, false)
        awaitChange(third)
        assertEquals(2, coin.records.size)
        assertEquals(2, recorder.records().size)
    }

    @Test fun startingAgainClearsOnlyTheCurrentHistory() {
        recorder.open(uid)
        val before = changes
        recorder.save(snapshot, quotes, setOf("bitcoin"), 1_770_000_000_000L, true)
        awaitChange(before)
        val store = recorder.portfolioStore()
        val coin = recorder.forAsset("bitcoin")!!
        val cleared = changes
        recorder.clearAsset("bitcoin", coin)
        awaitChange(cleared)
        assertTrue(coin.records.isEmpty())
        assertEquals("The portfolio history stays", 1, recorder.records().size)
        recorder.reset()
        recorder.clearPortfolio(store)   // a store of the previous session: ignored
        assertNull(recorder.portfolioStore())
        assertTrue(recorder.records().isEmpty())
        assertNull("Nothing of the coin stays in memory", recorder.forAsset("bitcoin")!!.warning)
    }

    @Test fun answersForAnotherAccountAreIgnored() {
        recorder.open(uid)
        sameSession = false
        recorder.save(snapshot, quotes, setOf("bitcoin"), 1_770_000_000_000L, true)
        repeat(30) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(0, changes)
        assertTrue(recorder.records().isEmpty())
    }
}
