package com.coinfolio.portfolio

import android.os.Bundle
import android.os.Looper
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
import org.junit.Assert.assertSame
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
import org.robolectric.shadows.ShadowDialog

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
        AppLanguage.use(false)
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

    /** Whether a control on screen, a View or a Compose node alike, is described as starting with [prefix]. */
    private fun shows(prefix: String) =
        UiNodes.all(fixture.activity.window.decorView).any { it.description.startsWith(prefix) }

    private fun deliver(purchases: List<Portfolio.Purchase> = buys, pending: Boolean = false) {
        source.observer!!.onData(purchases, false, pending)
        source.observer!!.onAssets(emptyList(), false, false)
        source.observer!!.onBalanceOperations(ops, false, false)
        source.observer!!.onOtherAssets(others, false, false)
        idle()
        fixture.invoke("render")
        idle()
        // The page's Compose view stays and shows the page drawn again in a frame to come, on Compose's clock.
        compose.mainClock.advanceTimeByFrame()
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

    /**
     * The purchase form kept before a recreation (under «openForm» in the saved state, as installed versions keep it:
     * FormMemory) opens again with what was typed once the portfolio has loaded, and not before.
     */
    @Test fun theFormKeptOpensAgainOnceThePortfolioHasLoaded() {
        val typed = Bundle().apply {
            putString("date", "20-05-2026")
            putString("price", "60000")
            putString("quantity", "0.1")
            putString("paid", "6010")
        }
        val form = Bundle().apply {
            putString("kind", "purchase")
            putBundle("args", Bundle().apply { putString("coin", "bitcoin") })
            putBundle("fields", typed)
            putBundle("flags", Bundle().apply { putBoolean("typedOver", true) })
        }
        fixture.activity.formMemory.restore(Bundle().apply { putBundle("openForm", form) })
        val before = ShadowDialog.getLatestDialog()
        source.observer!!.onData(buys, false, false)
        idle()
        assertSame("Not before the coins and operations have loaded too", before, ShadowDialog.getLatestDialog())

        deliver()

        val dialog = ShadowDialog.getLatestDialog()
        assertTrue("The form opens again", dialog !== before && dialog.isShowing)
        compose.waitForIdleIfShown()
        idle()
        val fields = UiDates.fields(dialog.window!!.decorView).map { it.text }
        dialog.dismiss()
        assertEquals(listOf("20-05-2026", "60000", "0.1", "6010"), fields)
        assertFalse("Once", fixture.activity.formMemory.waiting())
    }

    /**
     * The choice of the coin of a new purchase kept before a recreation opens again, with the words searched for in
     * it and with «Добавить другой актив», once the portfolio has loaded; the coin chosen there opens the purchase form
     * for it, as before.
     */
    @Test fun theCoinChoiceKeptOpensAgainAndLeadsToThePurchase() {
        val form = Bundle().apply {
            putString("kind", "coinChoice")
            putBundle("args", Bundle().apply { putString("for", "purchase") })
            putBundle("fields", Bundle().apply { putString("query", "eth") })
        }
        fixture.activity.formMemory.restore(Bundle().apply { putBundle("openForm", form) })

        deliver()

        val choice = ShadowDialog.getLatestDialog()
        assertTrue("The choice opens again", choice.isShowing)
        WindowFrames.drawAfterLayout(choice.window!!)
        compose.waitForIdleIfShown()
        idle()
        val shown = UiNodes.texts(choice.window!!.decorView).map { it.value }
        assertTrue(shown.toString(), shown.contains("Выберите монету"))
        assertEquals(listOf("eth"), UiFields.all(choice.window!!.decorView).map { it.text })
        // «eth» is in Tether too: the coin whose ticker starts with it comes first.
        assertEquals(listOf("ethereum", "tether"), UiCoinChoice.listed(choice.window!!.decorView))
        val other = UiNodes.find(choice.window!!.decorView, "Добавить другой актив")
        assertNotNull("Another asset is offered again", other)
        assertTrue(UiCoinChoice.pick(choice.window!!.decorView, "ethereum"))
        idle()
        val purchase = ShadowDialog.getLatestDialog()
        assertTrue("The purchase form opens", purchase !== choice && purchase.isShowing)
        compose.waitForIdleIfShown()
        idle()
        val texts = UiNodes.texts(purchase.window!!.decorView).map { it.value }
        purchase.dismiss()
        assertTrue(texts.toString(), texts.any { "ETH" in it })
    }

    /** The exchange's connect form kept before a recreation opens again, for its exchange, once the portfolio has. */
    @Test fun theExchangeFormKeptOpensAgainForItsExchange() {
        val form = Bundle().apply {
            putString("kind", "exchange")
            putBundle("args", Bundle().apply { putString("exchange", "okx") })
        }
        fixture.activity.formMemory.restore(Bundle().apply { putBundle("openForm", form) })

        deliver()

        val dialog = ShadowDialog.getLatestDialog()
        assertTrue("The form opens again", dialog.isShowing)
        assertEquals("Подключить OKX", UiDialogs.title(dialog))
        dialog.dismiss()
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
