package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The swap form (OperationForms.showSwap: «Обмен BTC», Bitcoin given for another coin), as its tests open and use it:
 * as the app shows it (full screen, shrunk by the keyboard) on a phone in a hand (touch mode). 0.5 BTC is held at a
 * cost of $20,000 and quoted today at $60,000, as it was on 20 and 21 May 2026.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
abstract class SwapFormCase {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    protected val activity = controller.get()
    protected val coin = CoinForms(activity)

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
        for (day in 20..21) coin.closes["$COIN 2026-05-$day"] = CoinForms.QUOTE
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest), where it draws ([composing]). */
    @After fun close() {
        val composed = composing()
        coin.dismissAll()
        AppLanguage.use(false)
        Formats.rounded = false
        if (composed) compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends; Compose's queue too, where it draws. */
    protected fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        if (composing()) compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Whether Compose draws in the activity or the form. With nothing of it on screen its wait (waitForIdle) sits two
     * seconds at each call for something to come; the form, drawn by views alone, would take that at each step.
     */
    private fun composing(): Boolean =
        listOfNotNull(activity.window.decorView, ShadowDialog.getLatestDialog()?.window?.decorView)
            .any(::composes)

    private fun composes(view: View): Boolean =
        view is ViewRootForTest || view is ViewGroup && (0 until view.childCount).any { composes(view.getChildAt(it)) }

    /**
     * Opens the swap form on a phone in a hand (touch mode), its window drawn after each layout as on a device
     * ([WindowFrames]); returns it once shown.
     */
    protected fun open(): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.swap()
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /**
     * The five text fields: the date ([DATE]), the coins given ([GIVEN]), the price of the coin received ([PRICE]),
     * the coins received ([RECEIVED]) and the value ([VALUE]).
     */
    protected fun fields(dialog: Dialog): List<UiFields.Field> =
        UiDates.fields(dialog.window!!.decorView).also { assertEquals("Text fields", 5, it.size) }

    /** What the line under the price says: the text after the price's label. */
    protected fun priceNote(dialog: Dialog): String =
        texts(dialog).let { all -> all[all.indexOfFirst { it in PRICE_LABELS } + 1] }

    protected fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Where the cursor is in each field: null where it is not. */
    protected fun cursors(dialog: Dialog): List<Int?> = fields(dialog).map { it.cursor }

    /** What is typed in the field [at], and where the cursor is in it. */
    protected fun field(dialog: Dialog, at: Int): Pair<String, Int?> =
        fields(dialog)[at].let { it.text to it.cursor }

    protected fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    protected fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its fields: what is left, the profit, the coin received's cost; or what to type. */
    protected fun preview(dialog: Dialog): String =
        texts(dialog).single { text -> PREVIEWS.any { text.startsWith(it) } }

    /** The line under the preview that says what is wrong: the text after it (a button's, when nothing is wrong). */
    protected fun error(dialog: Dialog): String = texts(dialog).let { it[it.indexOf(preview(dialog)) + 1] }

    /**
     * A finger's tap on the form's field [at], just inside its text's start (in the first character, where a field
     * that kept the finger's place would put the cursor before the end).
     */
    protected fun tap(dialog: Dialog, at: Int) {
        val root = dialog.window!!.decorView
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val bounds = fields(dialog)[at].bounds
        val x = bounds.left + activity.resources.displayMetrics.density * TEXT_START_DP + 2 - origin[0]
        val y = bounds.exactCenterY() - origin[1]
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    /** Types [keys] at the cursor one key at a time, as the system's keyboard types them, the form drawn after each. */
    protected fun press(dialog: Dialog, keys: String) {
        for (key in keys) {
            assertTrue("A field has the cursor for «$key»", UiFields.press(dialog.window!!.decorView, key.toString()))
            settle()
        }
    }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    protected fun paste(dialog: Dialog, at: Int, value: String) {
        fields(dialog)[at].type(value)
        settle()
    }

    /** Puts the cursor in the field [field] at [at], as a tap there would. */
    protected fun place(dialog: Dialog, field: Int, at: Int) {
        fields(dialog)[field].place(at)
        settle()
    }

    /** Taps the button [named] (it opens the coin picker), then chooses the coin [id] there. */
    protected fun choose(dialog: Dialog, named: String, id: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
        assertTrue("The coin picker opens", coin.choosingCoin)
        coin.pick(id)
        settle()
    }

    /** Taps the form's «Сохранить». */
    protected fun save(dialog: Dialog) {
        UiDialogs.positive(dialog).press()
        settle()
    }

    /** What [purchase] holds. */
    protected fun bought(purchase: Portfolio.Purchase): List<Any> =
        listOf(purchase.id, purchase.coin, purchase.quantity, purchase.price, purchase.date, purchase.invested)

    /** What [sale] holds. */
    protected fun sold(sale: Portfolio.BalanceOperation): List<Any> =
        listOf(sale.id, sale.coin, sale.type, sale.quantity, sale.price, sale.proceeds, sale.date, sale.note)

    protected companion object {
        const val DATE = 0
        const val GIVEN = 1
        const val PRICE = 2
        const val RECEIVED = 3
        const val VALUE = 4

        /** The label of the price's field, in Russian and English. */
        val PRICE_LABELS = listOf("Цена получаемой монеты, USD", "Price of the coin received, USD")

        val TODAY: String = Portfolio.displayDate(LocalDate.now().toString())

        /** How the line under the fields starts: what is left, or what to type, in Russian and English. */
        val PREVIEWS = listOf(
            "Остаток BTC: ", "Укажите количества и стоимость сделки.", "Balance BTC: ",
            "Enter the quantities and the trade value.",
        )

        /** Digits with a decimal point. */
        const val NUMBER_KEYBOARD = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        /** A swap's id: «swap_» and a random UUID without its dashes. */
        val SWAP_ID = Regex("swap_[0-9a-f]{12}4[0-9a-f]{3}[89ab][0-9a-f]{15}")

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
