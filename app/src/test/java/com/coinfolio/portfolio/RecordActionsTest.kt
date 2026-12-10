package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetViewModel
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * What can be done with a coin's record, as the app offers it on a tap on the record: a list titled by the record (the
 * coin or what the operation is, and its date) with «Изменить …» and «Удалить …», and «Закрыть». «Изменить» opens the
 * record's form, «Удалить» asks first (CoinQuestionsTest), «Закрыть» does neither. In English too. Read as a person
 * sees them (UiDialogs), so these tests held for the platform's dialogs before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class RecordActionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    /** In Russian, on a phone in a hand (touch mode), as the forms the lists open are tested (PurchaseFormTest). */
    @Before fun russianInTouchMode() {
        I18n.use(false)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
    }

    @After fun close() {
        coin.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Lets what was asked show, with the clock moved on so a form's motion ends, Compose's part included. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The dialog opened last, once it shows. */
    private fun latest(): Dialog {
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** What [list] offers: its title, its rows, its button that goes back and whether it offers another. */
    private fun offered(list: Dialog) = listOf(
        UiDialogs.title(list),
        UiDialogs.items(list),
        UiDialogs.negative(list).text,
        UiDialogs.positive(list).shown,
    )

    /**
     * Picks the row [index] of [list] as a finger would; returns the form it opens once shown, its window drawn after
     * each layout as on a device (WindowFrames, as PurchaseFormTest opens it).
     */
    private fun chooseForm(list: Dialog, index: Int): Dialog {
        assertTrue(UiDialogs.choose(list, index))
        shadowOf(Looper.getMainLooper()).idle()
        val form = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(form.window!!)
        settle()
        return form
    }

    /** Whether [form] says [heading] (the purchase's form says it in its own heading). */
    private fun says(form: Dialog, heading: String): Boolean =
        UiDialogs.title(form) == heading || UiNodes.texts(form.window!!.decorView).any { it.value == heading }

    @Test fun aPurchaseOffersToChangeOrDeleteItAndChangingOpensItsForm() {
        coin.purchaseActions(CoinForms.PURCHASE)
        val actions = latest()

        assertEquals(
            listOf("BTC · ${Portfolio.displayDate(CoinForms.PURCHASE.date)}",
                listOf("Изменить покупку", "Удалить покупку"), "Закрыть", false),
            offered(actions),
        )
        val form = chooseForm(actions, 0) // «Изменить покупку»

        assertFalse("the list closes", actions.isShowing)
        assertTrue("the purchase's form opened", says(form, "Изменить покупку"))
        assertEquals(emptyList<String>(), coin.deleted)
    }

    @Test fun anOperationOffersToChangeOrDeleteItAndChangingOpensItsForm() {
        coin.operationActions(CoinForms.FEE)
        val actions = latest()

        assertEquals(
            listOf("${AssetViewModel.title(CoinForms.FEE)} · ${Portfolio.displayDate(CoinForms.FEE.date)}",
                listOf("Изменить операцию", "Удалить операцию"), "Закрыть", false),
            offered(actions),
        )
        val form = chooseForm(actions, 0) // «Изменить операцию»

        assertFalse("the list closes", actions.isShowing)
        assertTrue("the fee's form opened", says(form, "Изменить комиссию"))
        assertEquals(emptyList<String>(), coin.deleted)
    }

    @Test fun closingEitherListDoesNothing() {
        for (open in listOf({ coin.purchaseActions(CoinForms.PURCHASE) }, { coin.operationActions(CoinForms.FEE) })) {
            open()
            val actions = latest()

            UiDialogs.negative(actions).press()
            settle()

            assertFalse(actions.isShowing)
            assertSame("nothing else opened", actions, ShadowDialog.getLatestDialog())
        }
        assertEquals(emptyList<String>(), coin.deleted)
    }

    @Test fun bothListsAreDrawnByCompose() {
        coin.purchaseActions(CoinForms.PURCHASE)
        val purchase = latest()
        coin.operationActions(CoinForms.FEE)
        val operation = latest()

        assertEquals(listOf("KitDialog", "KitDialog"), listOf(purchase, operation).map { it.javaClass.simpleName })
    }

    @Test fun bothListsAreOfferedInEnglish() {
        I18n.use(true)

        coin.purchaseActions(CoinForms.PURCHASE)
        val purchase = latest()
        assertEquals(listOf("Edit purchase", "Delete purchase"), UiDialogs.items(purchase))
        assertEquals("Close", UiDialogs.negative(purchase).text)
        coin.dismissAll()
        coin.operationActions(CoinForms.FEE)
        val operation = latest()
        assertEquals(listOf("Edit operation", "Delete operation"), UiDialogs.items(operation))
        assertEquals("Close", UiDialogs.negative(operation).text)
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
