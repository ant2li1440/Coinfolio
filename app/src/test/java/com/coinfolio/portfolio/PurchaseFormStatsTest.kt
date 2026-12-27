package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.PURCHASE
import com.coinfolio.portfolio.data.SaidUsageStats
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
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
 * What the statistics of use hear of the purchase form (PurchaseFormStats), once the user agreed to send them: that it
 * opened, for a new purchase or a saved one; that the purchase was saved; or, when it was closed without that, the
 * first field left empty or unreadable and whether saving was tried. Never what was typed. Nothing while the user has
 * not agreed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class PurchaseFormStatsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    @After fun close() {
        coin.dismissAll()
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    private fun agree() = AppContainer.of(activity).settings.setUsageStats(true)

    /** What the statistics were told of the purchase form, in turn. */
    private fun told(): List<String> =
        (AppContainer.of(activity).usageStats as SaidUsageStats).said.filter { it.startsWith("purchase_form") }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun open(existing: Portfolio.Purchase? = null): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.purchase(existing)
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    private fun paste(dialog: Dialog, at: Int, value: String) {
        UiDates.fields(dialog.window!!.decorView)[at].type(value)
        settle()
    }

    private fun press(dialog: Dialog, named: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
    }

    @Test fun nothingIsToldWhileTheUserHasNotAgreed() {
        val dialog = open()
        paste(dialog, PRICE, "50000")
        press(dialog, CANCEL)
        val saved = open()
        paste(saved, PRICE, "50000")
        paste(saved, COINS, "0.1")
        press(saved, ADD)
        assertEquals("Saved", 1, coin.purchases.size)
        assertEquals(emptyList<String>(), told())
    }

    @Test fun aNewPurchaseSavedIsToldOpenedAndSaved() {
        agree()
        val dialog = open()
        paste(dialog, PRICE, "50000")
        paste(dialog, COINS, "0.1")
        press(dialog, ADD)
        assertEquals("Saved", 1, coin.purchases.size)
        assertEquals(listOf("purchase_form_open kind=new", "purchase_form_save kind=new"), told())
    }

    /** Closed by «Отмена», by its back arrow or by the system's back: the first field left empty or unreadable. */
    @Test fun aFormClosedWithoutSavingSaysTheFirstFieldLeftEmptyOrUnreadable() {
        agree()
        val dialog = open()
        paste(dialog, PRICE, "50000")
        press(dialog, CANCEL)
        val noDate = open()
        paste(noDate, DATE, "")
        paste(noDate, PRICE, "50000")
        press(noDate, "Закрыть форму")
        val noSuchDay = open()
        paste(noSuchDay, DATE, "31-02-2026")
        noSuchDay.dismiss()
        settle()
        val unreadable = open()
        paste(unreadable, PRICE, "50000")
        paste(unreadable, COINS, "0.1")
        paste(unreadable, PAID, ".")
        press(unreadable, CANCEL)
        assertEquals(
            listOf("quantity", "date", "date", "paid").flatMap {
                listOf("purchase_form_open kind=new", "purchase_form_abandon kind=new stopped_at=$it tried_save=no")
            },
            told(),
        )
        assertEquals("Nothing saved", 0, coin.purchases.size)
    }

    @Test fun savingTriedAndRefusedIsTold() {
        agree()
        val dialog = open()
        press(dialog, ADD)
        press(dialog, CANCEL)
        assertEquals(
            listOf("purchase_form_open kind=new", "purchase_form_abandon kind=new stopped_at=price tried_save=yes"),
            told(),
        )
    }

    /** A saved purchase opened and closed as it was: every field is filled. */
    @Test fun aSavedPurchaseIsToldAsEdited() {
        agree()
        press(open(PURCHASE), CANCEL)
        val dialog = open(PURCHASE)
        press(dialog, "✓  Сохранить")
        assertEquals(
            listOf(
                "purchase_form_open kind=edit", "purchase_form_abandon kind=edit stopped_at=none tried_save=no",
                "purchase_form_open kind=edit", "purchase_form_save kind=edit",
            ),
            told(),
        )
    }

    /** A purchase in euros has a rate to fill too; one in US dollars does not. */
    @Test fun aPurchaseInAnotherCurrencyStopsAtItsRate() {
        agree()
        val dialog = open(IN_EUROS)
        paste(dialog, RATE, "")
        press(dialog, CANCEL)
        assertEquals(
            listOf("purchase_form_open kind=edit", "purchase_form_abandon kind=edit stopped_at=rate tried_save=no"),
            told(),
        )
    }

    /** The form opened again with what was typed after a recreation goes on: it is not told as opened again. */
    @Test fun aFormOpenedAgainAfterARecreationGoesOn() {
        agree()
        press(open(), ADD)
        val state = Bundle().also { coin.memory.save(it) }
        coin.dismissAll()
        settle()
        val before = told()
        coin.memory.restore(state)
        coin.reopen()
        settle()
        press(ShadowDialog.getLatestDialog(), CANCEL)
        assertEquals(
            "Saving was tried before the recreation",
            listOf("purchase_form_abandon kind=new stopped_at=price tried_save=yes"),
            told().drop(before.size),
        )
    }

    private companion object {
        const val DATE = 0
        const val PRICE = 1
        const val COINS = 2
        const val PAID = 3
        const val RATE = 4
        const val CANCEL = "Отмена"
        const val ADD = "✓  Добавить"
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        val IN_EUROS = Portfolio.Purchase("buy2", COIN, 0.1, "2026-03-15", Deal("EUR", 48_000.0, 4_810.0, 1.25))
    }
}
