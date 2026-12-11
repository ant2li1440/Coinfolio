package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** The purchases page in the real MainActivity: the heading, the table above the rows and the rows of its lazy list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class PurchasesScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun open() {
        fixture.set("selectedSection", "purchases")
        fixture.invoke("render")
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** [text] on screen under [v], in any case: from a TextView or a Compose text alike (UiNodes). */
    private fun findText(v: View, text: String): UiNodes.Text? =
        UiNodes.texts(v).firstOrNull { it.value.equals(text, ignoreCase = true) }

    @Suppress("UNCHECKED_CAST")
    private fun purchases() = fixture.get("purchases") as MutableList<Portfolio.Purchase>

    @Test fun headerAndEveryPurchaseAreShown() {
        open()
        // The count line and column labels: a part of the page at the top of its list.
        assertNotNull(findText(fixture.activity.window.decorView, "7 покупок"))
        assertNotNull(findText(fixture.activity.window.decorView, "Дата"))
        for (p in purchases()) compose.onNodeWithTag("purchase." + p.id).assertExists()
        // Seven purchases: the add button follows the rows.
        assertNotNull(UiNodes.find(fixture.activity.window.decorView, "+  Добавить покупку"))
    }

    @Test fun theHeadingIsThePagesTopRowRevealedAsThePageComes() {
        open()
        val page = (fixture.invoke("purchasesPage") as PurchasesPage).purchasesHost()
        assertSame("The page's top row is its list's", page, fixture.get("composeTop"))
        // The heading, then the table: the parts at the top of the list, the heading first.
        val parts = UiNodes.tagged(fixture.activity.window.decorView, PAGE_PART_TAG)
        assertEquals(2, parts.size)
        // The row revealed is as high as the heading: a row lower than it is not, and one as high is asked if the page
        // still slides (it is not here: nothing is revealed).
        val high = parts[0].height()
        var asked = 0
        page.reveal(high - 1, { asked++ > 0 }, REVEAL_ALPHA, REVEAL_MS, LinearInterpolator())
        assertEquals("Higher than a row a pixel lower", 0, asked)
        page.reveal(high, { asked++ > 0 }, REVEAL_ALPHA, REVEAL_MS, LinearInterpolator())
        assertEquals("As high as the heading", 1, asked)
        val heading = UiNodes.find(fixture.activity.window.decorView, "К портфелю")!!.bounds
        assertTrue("«К портфелю» is in the first part", parts[0].contains(heading))
    }

    @Test fun newestFirstByDefaultAndOldestFirstOnRequest() {
        open()
        val model = fixture.activity.let {
            androidx.lifecycle.ViewModelProvider(it)
                .get(com.coinfolio.portfolio.ui.purchases.PurchasesViewModel::class.java)
        }
        assertEquals("v2", model.state.value.lines.first().purchase.id) // 2026-04-01
        model.setNewestFirst(false)
        fixture.invoke("render")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("v1", model.state.value.lines.first().purchase.id) // 2025-10-01
    }

    @Test fun tappingARowOpensItsActions() {
        open()
        compose.onNodeWithTag("purchase.v3").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        @Suppress("UNCHECKED_CAST")
        val dialogs = fixture.get("accountDialogs") as List<Dialog>
        val shown = dialogs.lastOrNull { it.isShowing }
        assertNotNull("purchase actions", shown)
    }

    @Test fun theOrderIconAsksAndAnEmptyLedgerSaysSo() {
        open()
        compose.waitForIdleIfShown()
        assertTrue(UiNodes.find(fixture.activity.window.decorView, "Порядок покупок")!!.click())
        shadowOf(Looper.getMainLooper()).idle()
        val order = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertEquals(listOf("Сначала новые", "Сначала старые"), UiDialogs.items(order))
        assertEquals("Newest first is checked", 0, UiDialogs.chosen(order))
        assertTrue(UiDialogs.choose(order, 1))
        shadowOf(Looper.getMainLooper()).idle()
        val model = (fixture.invoke("purchasesModel") as com.coinfolio.portfolio.ui.purchases.PurchasesViewModel)
        assertEquals(false, model.newestFirst)
        purchases().clear()
        open()
        assertNotNull(findText(fixture.activity.window.decorView, "Покупок пока нет"))
        assertNotNull(findText(fixture.activity.window.decorView, "0 покупок"))
        assertNotNull(UiNodes.find(fixture.activity.window.decorView, "+  Добавить покупку"))
    }

    /** «Порядок покупок», opened from its icon on the purchases page. */
    private fun orderList(): Dialog {
        open()
        assertTrue(UiNodes.find(fixture.activity.window.decorView, shownText("Порядок покупок"))!!.click())
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return org.robolectric.shadows.ShadowDialog.getLatestDialog()
    }

    private fun model() = fixture.invoke("purchasesModel") as com.coinfolio.portfolio.ui.purchases.PurchasesViewModel

    @Test fun theOrderListClosesOnAChoiceAndClosingItKeepsTheOrder() {
        val order = orderList()
        assertEquals("drawn by Compose", "KitDialog", order.javaClass.simpleName)
        assertEquals("Порядок покупок", UiDialogs.title(order))
        assertEquals("Закрыть", UiDialogs.negative(order).text)

        UiDialogs.negative(order).press()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(order.isShowing)
        assertEquals("«Закрыть» keeps the order", true, model().newestFirst)

        val again = orderList()
        assertTrue(UiDialogs.choose(again, 1))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("a choice closes the list", again.isShowing)
        assertEquals(false, model().newestFirst)
    }

    @Test fun theOrderListIsOfferedInEnglish() {
        AppLanguage.use(true)
        try {
            val order = orderList()

            assertEquals("Purchase order", UiDialogs.title(order))
            assertEquals(listOf("Newest first", "Oldest first"), UiDialogs.items(order))
            assertEquals("Close", UiDialogs.negative(order).text)
        } finally {
            AppLanguage.use(false)
        }
    }

    @Test fun aLongTableBuildsRowsLazily() {
        val many = purchases()
        for (i in 0 until 120) many.add(Portfolio.Purchase("m$i", "bitcoin", .01, 50000.0 + i,
            "2024-%02d-%02d".format(1 + i % 12, 1 + i % 28), 500.0))
        open()
        assertNotNull(findText(fixture.activity.window.decorView, "127 покупок"))
        // Only the rows on screen exist; the oldest one is composed after scrolling to it.
        val composed = compose.onAllNodes(hasTestTag("purchases.list").not().and(
            androidx.compose.ui.test.SemanticsMatcher("purchase row") {
                it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }
                    ?.startsWith("purchase.") == true
            })).fetchSemanticsNodes().size
        assertTrue("composed $composed of 127", composed in 1..40)
        compose.onNodeWithTag("purchases.list").performScrollToNode(hasTestTag("purchase.v1"))
        compose.onNodeWithTag("purchase.v1").assertExists()
    }

    private companion object {
        /** A reveal as the frame asks it: from this opacity, over this many ms. */
        const val REVEAL_ALPHA = .76f
        const val REVEAL_MS = 245
    }
}
