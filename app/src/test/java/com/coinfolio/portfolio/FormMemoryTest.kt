package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.PURCHASE
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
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
 * The form on screen survives a recreation of the activity and the death of its process (FormMemory): the activity
 * keeps which form it is, what it was opened for and what is typed in its fields in its saved state, under «openForm»;
 * once the portfolio has loaded again the form opens again as it was. A form no longer on screen is not kept; of two
 * on screen, the last opened is. The form kept opens again once, and only a form of its kind takes what was typed.
 * The purchase form («Добавить покупку», «Изменить покупку») is kept so: its fields, whether what was paid is typed
 * over, and the purchase it edits, which it opens again only while the portfolio still holds it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class FormMemoryTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private var coin = CoinForms(activity)
    private val dialogs = mutableListOf<Dialog>()

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        coin.dismissAll()
        dialogs.forEach { it.dismiss() }
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A dialog on screen, for a form of FormMemory to be shown in. */
    private fun shown(): Dialog = Dialog(activity).also {
        it.show()
        dialogs += it
    }

    /** What [what] says, as a Bundle of strings. */
    private fun bundle(vararg what: Pair<String, String>) =
        Bundle().apply { what.forEach { putString(it.first, it.second) } }

    /** [state] written out and read back, as the system keeps it while the process is gone. */
    private fun parcelled(state: Bundle): Bundle {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(state)
            parcel.setDataPosition(0)
            return checkNotNull(parcel.readBundle(javaClass.classLoader))
        } finally {
            parcel.recycle()
        }
    }

    /** What [memory] keeps in the activity's saved state. */
    private fun saved(memory: FormMemory): Bundle = Bundle().also { memory.save(it) }

    @Test fun aFormOnScreenIsKeptWithItsKindWhatItIsForAndWhatIsTyped() {
        val memory = FormMemory()
        val form = memory.open("purchase", bundle("coin" to COIN))
        val price = form.field("price", "")
        form.field("date", "15-03-2026")
        val typedOver = form.flag("typedOver", false)
        form.shown(shown())
        price.fill("60000")
        typedOver[0] = true

        val kept = checkNotNull(saved(memory).getBundle(FormMemory.KEY)) { "The form is kept under «openForm»" }

        assertEquals("purchase", kept.getString("kind"))
        assertEquals(COIN, kept.getBundle("args")!!.getString("coin"))
        assertEquals("60000", kept.getBundle("fields")!!.getString("price"))
        assertEquals("15-03-2026", kept.getBundle("fields")!!.getString("date"))
        assertTrue(kept.getBundle("flags")!!.getBoolean("typedOver"))
    }

    @Test fun aFormNoLongerOnScreenOrNeverShownIsNotKept() {
        val memory = FormMemory()
        memory.open("never shown", Bundle()).field("name", "typed")
        assertFalse(saved(memory).containsKey(FormMemory.KEY))
        val closed = shown()
        memory.open("purchase", Bundle()).shown(closed)
        closed.dismiss()

        assertFalse("A closed form is not kept", saved(memory).containsKey(FormMemory.KEY))
    }

    @Test fun ofTwoFormsOnScreenTheLastOpenedIsKept() {
        val memory = FormMemory()
        memory.open("first", Bundle()).shown(shown())
        val second = shown()
        memory.open("second", Bundle()).shown(second)

        assertEquals("second", saved(memory).getBundle(FormMemory.KEY)!!.getString("kind"))
        second.dismiss()
        assertEquals("first", saved(memory).getBundle(FormMemory.KEY)!!.getString("kind"))
    }

    @Test fun theFormKeptOpensAgainOnceWithWhatWasTyped() {
        val before = FormMemory()
        val form = before.open("purchase", bundle("coin" to COIN, "purchase" to "buy1"))
        form.field("price", "").fill("51000")
        form.flag("typedOver", false)[0] = true
        form.shown(shown())
        val after = FormMemory()
        after.restore(parcelled(saved(before)))
        assertTrue("A form waits to open again", after.waiting())
        val opened = mutableListOf<String>()
        var reopened: FormMemory.Form? = null

        after.reopen { kind, args ->
            opened += "$kind ${args.getString("coin")} ${args.getString("purchase")}"
            reopened = after.open(kind, args)
        }

        assertEquals(listOf("purchase bitcoin buy1"), opened)
        val again = checkNotNull(reopened)
        assertTrue(again.reopened())
        assertEquals("What was typed", "51000", again.field("price", "").text)
        val date = again.field("date", "15-03-2026").text
        assertEquals("A field not kept starts as the form starts it", "15-03-2026", date)
        assertTrue("A flag as it was", again.flag("typedOver", false)[0])
        assertFalse("Opened once", after.waiting())
        after.reopen { kind, _ -> opened += kind }
        assertEquals(1, opened.size)
        val anew = after.open("purchase", Bundle())
        assertFalse("A form opened later starts anew", anew.reopened())
        assertEquals("", anew.field("price", "").text)
    }

    @Test fun onlyAFormOfTheKindKeptTakesWhatWasTyped() {
        val before = FormMemory()
        before.open("purchase", Bundle()).apply { field("price", "").fill("51000") }.shown(shown())
        val after = FormMemory()
        after.restore(saved(before))
        var other: FormMemory.Form? = null

        after.reopen { _, _ -> other = after.open("sale", Bundle()) }

        assertFalse(checkNotNull(other).reopened())
        assertEquals("", other!!.field("price", "").text)
    }

    @Test fun aFormForgottenDoesNotOpenAgainNorDoesAFreshStartHaveOne() {
        val before = FormMemory()
        before.open("purchase", Bundle()).shown(shown())
        val after = FormMemory()
        after.restore(saved(before))

        after.forget()

        assertFalse(after.waiting())
        after.reopen { kind, _ -> throw AssertionError("$kind opened again") }
        after.restore(null)
        assertFalse(after.waiting())
        after.restore(Bundle())
        assertFalse("A state with no form kept", after.waiting())
    }

    /** Opens the purchase form of [existing] (null: a new purchase of Bitcoin) on a phone in a hand; returns it. */
    private fun open(existing: Portfolio.Purchase? = null): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.purchase(existing)
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /**
     * The activity recreated with the form on screen: what it kept, written out and read back as after the death of its
     * process, reaches forms made anew, whose portfolio holds [ledger]; their form opens again. Returns its dialog,
     * or null if none opened.
     */
    private fun recreated(ledger: List<Portfolio.Purchase> = coin.ledger): Dialog? {
        val state = parcelled(saved(coin.memory))
        val before = ShadowDialog.getLatestDialog()
        coin.dismissAll()
        coin = CoinForms(activity).also { it.ledger += ledger }
        coin.memory.restore(state)
        coin.reopen()
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it !== before && it.isShowing } ?: return null
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 4, it.size) }

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    private fun paste(dialog: Dialog, at: Int, value: String) {
        fields(dialog)[at].type(value)
        settle()
    }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its rows: the price times the coins and the difference. */
    private fun sum(dialog: Dialog): String = texts(dialog).singleOrNull { it.startsWith(SUM) }.orEmpty()

    /** Taps what a screen reader calls [named]. */
    private fun press(dialog: Dialog, named: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
    }

    @Test fun aNewPurchaseOpensAgainAsTypedAndWhatWasPaidStaysTypedOver() {
        val dialog = open()
        paste(dialog, DATE, "20-05-2026")
        paste(dialog, PRICE, "60000")
        paste(dialog, COINS, "0.1")
        paste(dialog, PAID, "6010")

        val again = checkNotNull(recreated()) { "The form opens again" }

        assertNotSame(dialog, again)
        assertTrue(texts(again).contains("Добавить покупку"))
        assertEquals(listOf("20-05-2026", "60000", "0.1", "6010"), typed(again))
        assertEquals("Цена × количество: \$6 000,00\nРазница с вложенной суммой: \$10,00", sum(again))
        paste(again, COINS, "0.2")
        assertEquals("Typed over before: it stays", "6010", fields(again)[PAID].text)
        press(again, "✓  Добавить")
        val purchase = coin.purchases.single()
        assertEquals(listOf<Any>(COIN, 0.2, 60_000.0, "2026-05-20", 6_010.0),
            listOf(purchase.coin, purchase.quantity, purchase.price, purchase.date, purchase.invested))
        assertFalse(again.isShowing)
    }

    @Test fun whatWasPaidThatFollowedFollowsAfterTheRecreation() {
        val dialog = open()
        paste(dialog, PRICE, "3")
        paste(dialog, COINS, "2")
        assertEquals("6.0", fields(dialog)[PAID].text)

        val again = checkNotNull(recreated())

        assertEquals("6.0", fields(again)[PAID].text)
        paste(again, COINS, "5")
        assertEquals("It follows", "15.0", fields(again)[PAID].text)
    }

    @Test fun anEditedPurchaseOpensAgainForItself() {
        coin.ledger += PURCHASE
        val dialog = open(PURCHASE)
        paste(dialog, PRICE, "51000")

        val again = checkNotNull(recreated())

        assertTrue(texts(again).contains("Изменить покупку"))
        assertEquals(listOf("15-03-2026", "51000", "0.1", "5010.0"), typed(again))
        press(again, "✓  Сохранить")
        val purchase = coin.purchases.single()
        assertEquals("Written under its own id", PURCHASE.id, purchase.id)
        assertEquals(51_000.0, purchase.price, 0.0)
    }

    @Test fun aPurchaseDeletedMeanwhileDoesNotOpenAgain() {
        coin.ledger += PURCHASE
        val dialog = open(PURCHASE)
        paste(dialog, PRICE, "51000")

        assertNull("Deleted on another device: the form does not open", recreated(ledger = emptyList()))
        assertFalse(coin.memory.waiting())
    }

    @Test fun theFormClosedBeforeTheRecreationDoesNotOpenAgain() {
        val dialog = open()
        paste(dialog, PRICE, "60000")
        press(dialog, "Отмена")

        assertNull(recreated())
        assertSame("No form opened", dialog, ShadowDialog.getLatestDialog())
    }

    companion object {
        const val DATE = 0
        const val PRICE = 1
        const val COINS = 2
        const val PAID = 3
        const val SUM = "Цена × количество: "
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
