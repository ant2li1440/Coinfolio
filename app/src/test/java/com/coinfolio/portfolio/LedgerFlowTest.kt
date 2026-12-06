package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.LedgerRepository
import com.coinfolio.portfolio.data.LedgerRepositoryTest
import com.coinfolio.portfolio.data.LedgerState
import com.coinfolio.portfolio.domain.Portfolio
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Cloud snapshots reach the real MainActivity through LedgerRepository and show up on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class LedgerFlowTest {
    /** The signed-out card is Compose; the rule keeps its clock and frames in step with the other screen tests. */
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val source = LedgerRepositoryTest.FakeSource()
    private lateinit var buys: List<Portfolio.Purchase>
    private lateinit var ops: List<Portfolio.BalanceOperation>
    private lateinit var others: List<Portfolio.OtherAsset>

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        // Keep the fixture's records, then empty the screen so they arrive only through the ledger.
        @Suppress("UNCHECKED_CAST")
        val p = fixture.get("purchases") as MutableList<Portfolio.Purchase>

        @Suppress("UNCHECKED_CAST")
        val o = fixture.get("balanceOperations") as MutableList<Portfolio.BalanceOperation>

        @Suppress("UNCHECKED_CAST")
        val x = fixture.get("otherAssets") as MutableList<Portfolio.OtherAsset>
        buys = ArrayList(p); ops = ArrayList(o); others = ArrayList(x)
        p.clear(); o.clear(); x.clear()
        for (f in listOf("purchasesLoaded", "assetsLoaded", "operationsLoaded")) fixture.set(f, false)
        val ledger = LedgerRepository("visual-fixture", null, source)
        fixture.set("ledger", ledger)
        fixture.set("ledgerJob", ledger.observe(fixture.activity) { was, now ->
            fixture.invoke("applyLedger", arrayOf(LedgerState::class.java, LedgerState::class.java), was, now)
        })
        ledger.start()
        fixture.set("selectedSection", "portfolio")
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun find(v: View, match: (View) -> Boolean): View? {
        if (match(v)) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), match)?.let { return it }
        return null
    }

    private fun shows(prefix: String) = find(fixture.activity.window.decorView) {
        it.contentDescription?.toString()?.startsWith(prefix) == true
    } != null

    private fun deliver(purchases: List<Portfolio.Purchase> = buys, pending: Boolean = false) {
        source.observer!!.onData(purchases, false, pending)
        source.observer!!.onAssets(emptyList(), false, false)
        source.observer!!.onBalanceOperations(ops, false, false)
        source.observer!!.onOtherAssets(others, false, false)
        idle()
        fixture.invoke("render")
        idle()
    }

    @Test fun snapshotsFillThePortfolio() {
        assertFalse(fixture.get("purchasesLoaded") as Boolean)
        deliver()
        assertTrue(fixture.get("purchasesLoaded") as Boolean)
        assertTrue(fixture.get("operationsLoaded") as Boolean)
        assertEquals(buys.size, (fixture.get("purchases") as List<*>).size)
        assertEquals(others.size, (fixture.get("otherAssets") as List<*>).size)
        // Same figure as ScreensTest, where the fixture fills the fields directly.
        assertTrue("balance", shows("\$57 146,64"))
    }

    @Test fun flagOnlySnapshotKeepsTheRecordsAndUpdatesSyncState() {
        deliver(pending = true)
        assertTrue(fixture.get("pendingWrites") as Boolean)
        val shown = fixture.get("purchases")
        source.observer!!.onData(buys, false, false)
        idle()
        assertFalse(fixture.get("pendingWrites") as Boolean)
        assertEquals(buys.size, (shown as List<*>).size)
    }

    /** The figure the screen shows, read from the activity's calculation (the text animates to it). */
    private fun total(): Double =
        (fixture.invoke("analyticsSnapshot") as com.coinfolio.portfolio.domain.PortfolioAnalytics.Snapshot).totalValue

    @Test fun aRemovedPurchaseChangesTheTotal() {
        deliver()
        assertEquals(57146.64, total(), 0.005)
        deliver(buys.filter { it.coin != "chainlink" })
        // 150 LINK · 18.7 = 2 805 less.
        assertEquals(54341.64, total(), 0.005)
        assertEquals(buys.size - 1, (fixture.get("purchases") as List<*>).size)
    }

    @Test fun errorsReachTheStatusFields() {
        source.observer!!.onError("Нет доступа к данным")
        idle()
        assertEquals("Нет доступа к данным", fixture.get("purchasesError"))
        deliver()
        assertNull(fixture.get("purchasesError"))
        assertNotNull(fixture.get("ledger"))
    }
}
