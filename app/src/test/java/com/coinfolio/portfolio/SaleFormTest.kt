package com.coinfolio.portfolio

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.SALE
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The sale form (OperationForms.showSale), as the app shows it (full screen, shrunk by the keyboard) on a phone in a
 * hand (touch mode): «Продажа BTC» (a new sale) and «Изменить продажу». Bitcoin is held at 0.5 BTC that cost $20,000,
 * and is quoted today at $60,000. Five fields: the date (a keyboard of plain text, «Выбрать дату» picks it from a
 * calendar), the coins sold, the price of one, the dollars received (each digits with a decimal point) and a comment.
 * The price starts at today's quote; the dollars received follow the coins times the price until they are typed over.
 * Under the fields, what is held before and after, what the coins sold cost at the average price, and the profit, as
 * the numbers are typed. «Сохранить» writes the sale as typed (the comment without spaces at its ends), a saved one
 * under its own id; or it says what is wrong and writes nothing. In English the form says so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class SaleFormTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        coin.dismissAll()
        AppLanguage.use(false)
        Formats.rounded = false
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Opens the form of the sale [existing] (null: a new sale) on a phone in a hand (touch mode), its window drawn
     * after each layout as on a device ([WindowFrames]); returns it once shown.
     */
    private fun open(existing: Portfolio.BalanceOperation?): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.sale(existing)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /**
     * The form's five text fields: the date ([DATE]), the coins sold ([SOLD]), the price ([PRICE]), the dollars
     * received ([RECEIVED]), the comment ([NOTE]).
     */
    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 5, it.size) }

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Where the cursor is in each field: null where it is not. */
    private fun cursors(dialog: Dialog): List<Int?> = fields(dialog).map { it.cursor }

    /** What is typed in the field [at], and where the cursor is in it. */
    private fun field(dialog: Dialog, at: Int): Pair<String, Int?> =
        fields(dialog)[at].let { it.text to it.cursor }

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its fields: what is held before and after, the cost and the profit; or what to type. */
    private fun preview(dialog: Dialog): String =
        texts(dialog).single { text -> PREVIEWS.any { text.startsWith(it) } }

    /** The line under the preview that says what is wrong: the text after it (a button's, when nothing is wrong). */
    private fun error(dialog: Dialog): String = texts(dialog).let { it[it.indexOf(preview(dialog)) + 1] }

    /**
     * A finger's tap on the form's field [at], just inside its text's start (in the first character, where a field
     * that kept the finger's place would put the cursor before the end).
     */
    private fun tap(dialog: Dialog, at: Int) {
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
    private fun press(dialog: Dialog, keys: String) {
        for (key in keys) {
            assertTrue("A field has the cursor for «$key»", UiFields.press(dialog.window!!.decorView, key.toString()))
            settle()
        }
    }

    /** Puts [value] in the field [at] in place of what is there, as pasted; the form drawn after it. */
    private fun paste(dialog: Dialog, at: Int, value: String) {
        fields(dialog)[at].type(value)
        settle()
    }

    /** Puts the cursor in the field [field] at [at], as a tap there would. */
    private fun place(dialog: Dialog, field: Int, at: Int) {
        fields(dialog)[field].place(at)
        settle()
    }

    /** Taps the form's «Сохранить». */
    private fun save(dialog: Dialog) {
        UiDialogs.positive(dialog).press()
        settle()
    }

    private fun assertWrote(expected: Portfolio.BalanceOperation, actual: Portfolio.BalanceOperation) {
        val fields = { o: Portfolio.BalanceOperation ->
            listOf<Any>(o.id, o.coin, o.type, o.quantity, o.price, o.proceeds, o.date, o.note)
        }
        assertEquals(fields(expected), fields(actual))
    }

    @Test fun aSaleIsTypedAndWrittenWithWhatCameIn() {
        val dialog = open(null)
        assertEquals("Продажа BTC", UiDialogs.title(dialog))
        val labels = listOf(
            "Дата, ДД-ММ-ГГГГ", "Выбрать дату", "Продано, BTC", "Цена за 1 BTC, USD",
            "Получено на счёт, USD (после комиссии биржи)", "Комментарий",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertEquals("Сохранить", UiDialogs.positive(dialog).text)
        assertEquals("Today, today's quote", listOf(TODAY, "", "60000.0", "", ""), typed(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null, null, null), cursors(dialog))
        assertEquals("Укажите количество, цену и полученную сумму.", preview(dialog))
        tap(dialog, DATE)
        assertEquals("A tap puts the cursor after the date", TODAY.length, fields(dialog)[DATE].cursor)
        assertEquals("A keyboard of digits: the dashes are the field's", InputType.TYPE_CLASS_NUMBER, keyboard(dialog))
        paste(dialog, DATE, "15-03-2026")
        tap(dialog, SOLD)
        assertEquals("A tap gives the coins the cursor", 0, fields(dialog)[SOLD].cursor)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "0.1")
        assertEquals("The coins times the price", "6000.00", fields(dialog)[RECEIVED].text)
        val sold = "Остаток: 0,5 → 0,4 BTC\nСебестоимость проданного: $4 000,00 (по средней цене)\n" +
            "Прибыль по сделке: +$2 000,00"
        assertEquals(sold, preview(dialog))
        tap(dialog, RECEIVED)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        paste(dialog, RECEIVED, "5990")
        assertEquals("Прибыль по сделке: +$1 990,00", preview(dialog).lines().last())
        tap(dialog, NOTE)
        assertEquals("A keyboard for plain text", InputType.TYPE_CLASS_TEXT, keyboard(dialog))
        press(dialog, "Binance ")
        save(dialog)
        val written = coin.saved.single()
        assertTrue("A new id: ${written.id}", written.id.matches(NEW_ID))
        val sale = Portfolio.BalanceOperation.sale(written.id, COIN, 0.1, 60_000.0, 5_990.0, "2026-03-15", "Binance")
        assertWrote(sale, written)
        assertFalse("The form closes", dialog.isShowing)
    }

    /**
     * The dollars received follow the coins times the price, in cents (or whole dollars with amounts rounded), until
     * they are typed over; from then on they stay as typed.
     */
    @Test fun whatCameInFollowsThePriceUntilTypedOver() {
        val dialog = open(null)
        tap(dialog, SOLD)
        press(dialog, "0.1")
        tap(dialog, PRICE)
        paste(dialog, PRICE, "61234.567")
        assertEquals("In cents", "6123.46", fields(dialog)[RECEIVED].text)
        Formats.rounded = true
        paste(dialog, PRICE, "61234.5")
        assertEquals("In whole dollars", "6123", fields(dialog)[RECEIVED].text)
        Formats.rounded = false
        tap(dialog, RECEIVED)
        paste(dialog, RECEIVED, "6100")
        paste(dialog, PRICE, "70000")
        assertEquals("Typed over: it stays", "6100", fields(dialog)[RECEIVED].text)
        tap(dialog, SOLD)
        press(dialog, "5")
        assertEquals("Typed over: it stays", listOf("0.15", "70000", "6100"), typed(dialog).subList(SOLD, NOTE))
        save(dialog)
        val written = coin.saved.single()
        assertEquals(listOf(0.15, 70_000.0, 6_100.0), listOf(written.soldQuantity(), written.price, written.proceeds))
    }

    @Test fun aSavedSaleShowsWhatItHoldsAndIsWrittenUnderItsId() {
        val dialog = open(SALE)
        assertEquals("Изменить продажу", UiDialogs.title(dialog))
        val held = listOf("15-03-2026", "0.1", "50000.0", "4990.0", "Binance")
        assertEquals("What it holds, not today's quote", held, typed(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null, null, null), cursors(dialog))
        val shown = "Остаток: 0,6 → 0,5 BTC\nСебестоимость проданного: $4 000,00 (по средней цене)\n" +
            "Прибыль по сделке: +$990,00"
        assertEquals("The sale in place of itself", shown, preview(dialog))
        tap(dialog, SOLD)
        assertEquals("A tap puts the cursor after the coins", "0.1" to 3, field(dialog, SOLD))
        press(dialog, "2")
        assertEquals("What came in stays as it was saved", "4990.0", fields(dialog)[RECEIVED].text)
        tap(dialog, NOTE)
        assertEquals("A tap puts the cursor after the comment", "Binance".length, fields(dialog)[NOTE].cursor)
        press(dialog, " P2P")
        save(dialog)
        val sale = Portfolio.BalanceOperation.sale("sale1", COIN, 0.12, 50_000.0, 4_990.0, "2026-03-15", "Binance P2P")
        assertWrote(sale, coin.saved.single())
    }

    /**
     * «Выбрать дату» opens a calendar at the date in the field (today when the field has none), up to today; the date
     * picked goes in the field, the cursor (when the field has it) at its start.
     */
    @Test fun theDateIsPickedFromTheCalendar() {
        val dialog = open(SALE)
        tap(dialog, DATE)
        assertTrue(UiNodes.find(dialog.window!!.decorView, "Выбрать дату")!!.click())
        settle()
        val picker = ShadowDialog.getLatestDialog() as DatePickerDialog
        val opened = picker.datePicker.let { listOf(it.year, it.month + 1, it.dayOfMonth) }
        assertEquals("At the date in the field", listOf(2026, 3, 15), opened)
        assertTrue("Up to today", picker.datePicker.maxDate <= System.currentTimeMillis())
        picker.updateDate(2026, 1, 1)
        picker.getButton(DatePickerDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertEquals("01-02-2026" to 0, field(dialog, DATE))
        save(dialog)
        assertEquals("2026-02-01", coin.saved.single().date)
        val again = open(null)
        paste(again, DATE, "31-02-2026")
        assertTrue(UiNodes.find(again.window!!.decorView, "Выбрать дату")!!.click())
        settle()
        val today = LocalDate.now()
        val shown = (ShadowDialog.getLatestDialog() as DatePickerDialog).datePicker
        assertEquals("No date in the field: today", listOf(today.year, today.monthValue, today.dayOfMonth),
            listOf(shown.year, shown.month + 1, shown.dayOfMonth))
    }

    /**
     * Each number takes from the keyboard what a number is typed with: digits and one point. A letter, a space, a comma
     * or a minus is not typed, the cursor staying where it was.
     */
    @Test fun theNumbersKeepTheDigitsAndOnePointOfWhatIsTyped() {
        val dialog = open(null)
        tap(dialog, SOLD)
        press(dialog, "0-.1.5x")
        assertEquals("0.15" to 4, field(dialog, SOLD))
        tap(dialog, PRICE)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        place(dialog, PRICE, 2)
        press(dialog, "a-")
        assertEquals("Nothing typed, the cursor where it was", "60000.0" to 2, field(dialog, PRICE))
        tap(dialog, RECEIVED)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        paste(dialog, RECEIVED, "")
        press(dialog, "1 0,0-0")
        assertEquals("1000" to 4, field(dialog, RECEIVED))
    }

    /**
     * Delete with the cursor at the very start of a field deletes what is after it, however the keyboard deletes (as
     * NumberField has it), and the form writes what is left.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val dialog = open(SALE)
        val root = dialog.window!!.decorView
        tap(dialog, PRICE)
        place(dialog, PRICE, 0)
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("0000.0", "000.0", "00.0"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start keeps the cursor there", left to 0, field(dialog, PRICE))
        }
        tap(dialog, NOTE)
        place(dialog, NOTE, 0)
        assertTrue(UiFields.delete(root, UiFields.Deleting.TEXT))
        settle()
        assertEquals("inance", fields(dialog)[NOTE].text)
        save(dialog)
        assertEquals(listOf<Any>(0.0, "inance"), coin.saved.single().let { listOf(it.price, it.note) })
    }

    /**
     * The date is typed in digits alone: the field puts the dashes in and takes each away with its digit, so a day
     * deleted is typed again as two digits; a date pasted year first is turned day first.
     */
    @Test fun theDateIsTypedInDigitsAndTheFieldPutsTheDashesIn() {
        val dialog = open(null)
        val root = dialog.window!!.decorView
        fun delete(times: Int) = repeat(times) {
            assertTrue("A field has the cursor", UiFields.delete(root, UiFields.Deleting.TEXT))
            settle()
        }
        fun place(at: Int) {
            fields(dialog)[DATE].place(at)
            settle()
        }
        paste(dialog, DATE, "26-12-2026")
        tap(dialog, DATE)
        place(0)
        assertTrue(UiFields.delete(root, UiFields.Deleting.HARD_KEY))
        settle()
        assertEquals("Delete at the start deletes the first digit", "61-22-026" to 0, field(dialog, DATE))
        paste(dialog, DATE, "26-12-2026")
        place("26-".length)
        delete(2)
        assertEquals("The day is deleted, its dash with its last digit", "12-20-26" to 0, field(dialog, DATE))
        press(dialog, "15")
        assertEquals("The day typed again, no dash typed", "15-12-2026" to 3, field(dialog, DATE))
        press(dialog, "03")
        assertEquals("In a whole date digits take the next ones' place", "15-03-2026" to 6, field(dialog, DATE))
        place("15-03-2026".length)
        delete(DATE_DIGITS)
        assertEquals("Eight deletes delete the eight digits and the dashes", "" to 0, field(dialog, DATE))
        press(dialog, "5-4-2026")
        assertEquals("A day and a month of one digit, ended with a dash", "05-04-2026" to 10, field(dialog, DATE))
        paste(dialog, DATE, "2026-03-15")
        assertEquals("15-03-2026", fields(dialog)[DATE].text)
        paste(dialog, SOLD, "0.01")
        paste(dialog, RECEIVED, "600")
        save(dialog)
        assertEquals("2026-03-15", coin.saved.single().date)
    }

    /** What is wrong is said under the fields, the form stays open, and nothing is written until it is put right. */
    @Test fun whatIsWrongIsSaidAndNothingIsWritten() {
        val dialog = open(null)
        fun said(after: () -> Unit): String {
            after()
            save(dialog)
            assertTrue("The form stays open", dialog.isShowing)
            return error(dialog)
        }
        assertEquals("Nothing typed", "Проверьте числа: количество, цену и сумму.", said {})
        tap(dialog, SOLD)
        assertEquals("A point alone", "Проверьте числа: количество, цену и сумму.", said { press(dialog, ".") })
        assertEquals("Zero", "Количество проданных монет должно быть больше нуля.", said { press(dialog, "0") })
        press(dialog, "1")
        val dates = listOf(
            "31-02-2026" to "Укажите существующую календарную дату.",
            "15-03-20" to "Укажите дату в формате ДД-ММ-ГГГГ.",
            "01-01-2099" to "Дата операции должна быть не позднее сегодняшнего дня.",
        )
        for ((date, error) in dates) assertEquals("The date «$date»", error, said { paste(dialog, DATE, date) })
        assertTrue("Nothing is written", coin.saved.isEmpty())
        paste(dialog, DATE, "15-03-2026")
        save(dialog)
        assertEquals(listOf(0.01, 600.0), coin.saved.single().let { listOf(it.soldQuantity(), it.proceeds) })
    }

    /**
     * The form lets the keyboard open (a dialog without a text field in its view at first keeps it away from its
     * window: AlertController), fills the screen, and the keyboard shrinks it rather than covering the fields.
     */
    @Test fun theKeyboardCanOpenAndShrinksTheForm() {
        for (existing in listOf(null, SALE)) {
            val window = open(existing).window!!
            val flags = window.attributes.flags
            assertEquals("Window flags for $existing", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
            val resize = window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, resize)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.width)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.height)
            coin.dismissAll()
        }
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(
        UiDialogs.negative(dialog),
        UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog),
    ).map { button -> button.text.takeIf { button.shown } }

    /** The form offers «Отмена» and «Сохранить», and nothing more; in English «Cancel» and «Save». */
    @Test fun theFormOffersCancelAndSave() {
        assertEquals(listOf("Отмена", "Сохранить", null), buttons(open(null)))
        coin.dismissAll()
        AppLanguage.use(true)
        assertEquals(listOf("Cancel", "Save", null), buttons(open(null)))
    }

    /** «Отмена» closes the form, what was typed in it written nowhere. */
    @Test fun cancelClosesTheFormAndWritesNothing() {
        val dialog = open(null)
        tap(dialog, SOLD)
        press(dialog, "0.1")
        assertTrue(UiDialogs.negative(dialog).press())
        settle()
        assertFalse("«Отмена» closes the form", dialog.isShowing)
        assertTrue("Nothing is written", coin.saved.isEmpty())
    }

    @Test fun theFormIsDrawnByCompose() {
        assertEquals("KitDialog", open(null).javaClass.simpleName)
    }

    @Test fun inEnglishTheFormSaysSoToo() {
        AppLanguage.use(true)
        val dialog = open(null)
        assertEquals("Sale BTC", UiDialogs.title(dialog))
        val labels = listOf(
            "Date, DD-MM-YYYY", "Choose date", "Sold, BTC", "Price per 1 BTC, USD",
            "Received to account, USD (after exchange fee)", "Comment",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertEquals("Save", UiDialogs.positive(dialog).text)
        assertEquals("Enter the quantity, price and amount received.", preview(dialog))
        save(dialog)
        assertEquals("Check the numbers: quantity, price and amount.", error(dialog))
        tap(dialog, SOLD)
        press(dialog, "0.1")
        val sold = "Balance: 0.5 → 0.4 BTC\nCost of coins sold: $4,000.00 (at average cost)\n" +
            "Profit on the trade: +$2,000.00"
        assertEquals(sold, preview(dialog))
        save(dialog)
        assertEquals(-0.1, coin.saved.single().quantity, 0.0)
        val edited = open(SALE)
        assertEquals("Edit sale", UiDialogs.title(edited))
    }

    private companion object {
        /** The digits of a date: a delete at its end for each deletes all of it, dashes and all. */
        const val DATE_DIGITS = 8
        const val DATE = 0
        const val SOLD = 1
        const val PRICE = 2
        const val RECEIVED = 3
        const val NOTE = 4

        val TODAY: String = Portfolio.displayDate(LocalDate.now().toString())

        /** How the line under the fields starts: what is held, or what to type, in Russian and English. */
        val PREVIEWS = listOf(
            "Остаток: ", "Укажите количество, цену и полученную сумму.",
            "Balance: ", "Enter the quantity, price and amount received.",
        )

        /** Digits with a decimal point. */
        const val NUMBER_KEYBOARD = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        /** A random UUID, as a new operation's id is. */
        val NEW_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
