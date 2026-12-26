package com.coinfolio.portfolio

import android.app.DatePickerDialog
import android.app.Dialog
import android.content.DialogInterface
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
import com.coinfolio.portfolio.CoinForms.Companion.ADJUSTMENT
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.FEE
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
 * The forms of a coin's balance (OperationForms.showBalanceOperation), as the app shows them (full screen, shrunk by
 * the keyboard) on a phone in a hand (touch mode): «Списать комиссию» (a new fee) and «Изменить комиссию», «Указать
 * фактический остаток» (a new operation that is not a fee: the difference from what is held is written, after it is
 * confirmed) and «Изменить корректировку». Bitcoin is held at 0.5 BTC. Each has three fields: the date (a keyboard of
 * plain text, «Выбрать дату» picks it from a calendar), the coins (digits with a decimal point; an adjustment takes a
 * sign too, at the very start only) and a comment. Under them, what the balance is now, the change and the balance
 * after it, as the coins are typed. «Сохранить» writes the operation as typed, a saved one under its own id; or it says
 * what is wrong and writes nothing. In English the forms say so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class BalanceFormTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val balance = CoinForms(activity)

    @Before fun russian() {
        AppLanguage.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        balance.dismissAll()
        AppLanguage.use(false)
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
     * Opens the form of [existing] (null: a new fee if [fee], else the actual balance) on a phone in a hand (touch
     * mode), its window drawn after each layout as on a device ([WindowFrames]); returns it once shown.
     */
    private fun open(existing: Portfolio.BalanceOperation?, fee: Boolean): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        balance.show(existing, fee)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** The form's three text fields: the date ([DATE]), the coins ([COINS]), the comment ([NOTE]). */
    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 3, it.size) }

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Where the cursor is in each field: null where it is not. */
    private fun cursors(dialog: Dialog): List<Int?> = fields(dialog).map { it.cursor }

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its fields of the balance: now, the change, after it; or what to type. */
    private fun preview(dialog: Dialog): String =
        texts(dialog).single { text -> PREVIEWS.any { text.startsWith(it) } }

    /** The line under the balance that says what is wrong: the text after it (a button's, when nothing is wrong). */
    private fun error(dialog: Dialog): String = texts(dialog).let { it[it.indexOf(preview(dialog)) + 1] }

    /** The coins field: what is typed, and where the cursor is. */
    private fun coins(dialog: Dialog): Pair<String, Int?> = fields(dialog)[COINS].let { it.text to it.cursor }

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

    /** Puts the cursor in the coins field at [at], as a tap there would. */
    private fun place(dialog: Dialog, at: Int) {
        fields(dialog)[COINS].place(at)
        settle()
    }

    /** Taps the dialog's [button] («Сохранить», «Проверить разницу», «Применить», «Назад»). */
    private fun tapButton(dialog: Dialog, button: Int = DialogInterface.BUTTON_POSITIVE) {
        UiDialogs.button(dialog, button).press()
        settle()
    }

    private fun assertWrote(expected: Portfolio.BalanceOperation, actual: Portfolio.BalanceOperation) {
        val fields = { o: Portfolio.BalanceOperation -> listOf<Any>(o.id, o.coin, o.type, o.quantity, o.date, o.note) }
        assertEquals(fields(expected), fields(actual))
    }

    @Test fun aFeeIsTypedAndWrittenAsCoinsTakenAway() {
        val dialog = open(null, fee = true)
        assertEquals("Списать комиссию", UiDialogs.title(dialog))
        val labels = listOf("Дата, ДД-ММ-ГГГГ", "Выбрать дату", "Списать монет, BTC", "Комментарий")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertEquals("Сохранить", UiDialogs.positive(dialog).text)
        assertEquals("Today, nothing else", listOf(TODAY, "", ""), typed(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null), cursors(dialog))
        assertEquals("Укажите количество монет.", preview(dialog))
        tap(dialog, DATE)
        assertEquals("A tap puts the cursor after the date", TODAY.length, fields(dialog)[DATE].cursor)
        assertEquals("A keyboard of digits: the dashes are the field's", InputType.TYPE_CLASS_NUMBER, keyboard(dialog))
        paste(dialog, DATE, "15-03-2026")
        tap(dialog, COINS)
        assertEquals("A tap gives the coins the cursor", 0, fields(dialog)[COINS].cursor)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "-0.001")
        assertEquals("No minus is typed: a fee takes coins away", "0.001" to 5, coins(dialog))
        assertEquals("Сейчас: 0,5 BTC\nИзменение: −0,001\nПосле операции: 0,499", preview(dialog))
        tap(dialog, NOTE)
        assertEquals("A keyboard for plain text", InputType.TYPE_CLASS_TEXT, keyboard(dialog))
        press(dialog, "сеть")
        tapButton(dialog)
        val written = balance.saved.single()
        assertTrue("A new id: ${written.id}", written.id.matches(NEW_ID))
        assertWrote(Portfolio.BalanceOperation(written.id, COIN, "fee", -0.001, "2026-03-15", "сеть"), written)
        assertFalse("The form closes", dialog.isShowing)
    }

    @Test fun aSavedFeeShowsWhatItHoldsAndIsWrittenUnderItsId() {
        val dialog = open(FEE, fee = true)
        assertEquals("Изменить комиссию", UiDialogs.title(dialog))
        assertEquals("The coins taken away, without a sign", listOf("15-03-2026", "0.001", "сеть"), typed(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null), cursors(dialog))
        assertEquals("The fee in place of itself", "Сейчас: 0,5 BTC\nИзменение: −0,001\nПосле операции: 0,5",
            preview(dialog))
        tap(dialog, COINS)
        assertEquals("A tap puts the cursor after the coins", "0.001" to 5, coins(dialog))
        press(dialog, "5")
        assertEquals("Сейчас: 0,5 BTC\nИзменение: −0,0015\nПосле операции: 0,4995", preview(dialog))
        tap(dialog, NOTE)
        assertEquals("A tap puts the cursor after the comment", "сеть".length, fields(dialog)[NOTE].cursor)
        press(dialog, " BTC")
        tapButton(dialog)
        assertWrote(Portfolio.BalanceOperation("fee1", COIN, "fee", -0.0015, "2026-03-15", "сеть BTC"),
            balance.saved.single())
    }

    /**
     * An adjustment's coins take a plus or a minus, at the very start only: a sign typed anywhere else, a second sign,
     * or anything typed before the sign is not typed at all, the cursor staying where it was. A piece pasted keeps its
     * sign at its start (after what is not typed, a space), its digits and its last point.
     */
    @Test fun anAdjustmentTakesASignAtTheStartOnly() {
        val dialog = open(ADJUSTMENT, fee = false)
        assertEquals("Изменить корректировку", UiDialogs.title(dialog))
        val label = "Изменение количества со знаком + или −, BTC"
        assertTrue(texts(dialog).toString(), texts(dialog).contains(label))
        assertEquals(listOf("15-03-2026", "0.01", "сверка"), typed(dialog))
        tap(dialog, COINS)
        assertEquals("A keyboard of digits with a decimal point and a sign", SIGNED_KEYBOARD, keyboard(dialog))
        paste(dialog, COINS, "+-1.2.3x")
        assertEquals("Pasted: the sign at its start, the last point", "+12.3" to 5, coins(dialog))
        paste(dialog, COINS, " -0.5")
        assertEquals("Pasted with a space before its sign", "-0.5" to 4, coins(dialog))
        paste(dialog, COINS, "")
        press(dialog, "0-.0+5")
        assertEquals("No sign after the start", "0.05" to 4, coins(dialog))
        place(dialog, 0)
        press(dialog, "-")
        assertEquals("A minus at the start", "-0.05" to 1, coins(dialog))
        for (key in listOf("+", "-", "7")) {
            place(dialog, 0)
            press(dialog, key)
            assertEquals("«$key» before the sign", "-0.05" to 0, coins(dialog))
        }
        place(dialog, 1)
        press(dialog, "-")
        assertEquals("A second minus after the first", "-0.05" to 1, coins(dialog))
        assertEquals("Сейчас: 0,5 BTC\nИзменение: −0,05\nПосле операции: 0,44", preview(dialog))
        tapButton(dialog)
        assertWrote(Portfolio.BalanceOperation("adj1", COIN, "adjustment", -0.05, "2026-03-15", "сверка"),
            balance.saved.single())
    }

    /**
     * The actual balance starts at what is held; «Проверить разницу» asks to confirm the difference, «Назад» goes back
     * to the form, and «Применить» writes the difference as an adjustment. The balance already as typed is said, and
     * nothing is written.
     */
    @Test fun theActualBalanceIsWrittenAsTheDifferenceOnceConfirmed() {
        val dialog = open(null, fee = false)
        assertEquals("Указать фактический остаток", UiDialogs.title(dialog))
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Фактический остаток, BTC"))
        assertEquals("Проверить разницу", UiDialogs.positive(dialog).text)
        assertEquals("What is held", listOf(TODAY, "0.5", ""), typed(dialog))
        assertEquals("Сейчас: 0,5 BTC\nИзменение: 0\nПосле операции: 0,5", preview(dialog))
        tapButton(dialog)
        assertEquals("Остаток уже соответствует указанному. Корректировка не требуется.", error(dialog))
        tap(dialog, COINS)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        assertEquals("A tap puts the cursor after the balance", "0.5" to 3, coins(dialog))
        press(dialog, "-5")
        assertEquals("No minus is typed", "0.55" to 4, coins(dialog))
        assertEquals("Сейчас: 0,5 BTC\nИзменение: +0,05\nПосле операции: 0,55", preview(dialog))
        tapButton(dialog)
        val confirmation = ShadowDialog.getLatestDialog()
        assertNotSame("A confirmation over the form", dialog, confirmation)
        assertEquals("Применить корректировку?", UiDialogs.title(confirmation))
        val said = "Текущий остаток: 0,5 BTC\nФактический остаток: 0,55\nЗапишем изменение: +0,05\n" +
            "Вложенная сумма останется прежней."
        assertEquals(said, UiDialogs.message(confirmation))
        assertEquals("Применить", UiDialogs.positive(confirmation).text)
        tapButton(confirmation, DialogInterface.BUTTON_NEGATIVE)
        assertTrue("«Назад» keeps the form", dialog.isShowing)
        assertTrue("Nothing is written before it is confirmed", balance.saved.isEmpty())
        tapButton(dialog)
        tapButton(ShadowDialog.getLatestDialog())
        val written = balance.saved.single()
        assertTrue("A new id: ${written.id}", written.id.matches(NEW_ID))
        val difference = Portfolio.quantityDifference(0.55, CoinForms.HELD)
        assertWrote(Portfolio.BalanceOperation(written.id, COIN, "adjustment", difference, TODAY_ISO, ""), written)
        assertFalse("The form closes", dialog.isShowing)
    }

    /**
     * «Выбрать дату» opens a calendar at the date in the field (today when the field has none), up to today; the date
     * picked goes in the field, the cursor (when the field has it) at its start.
     */
    @Test fun theDateIsPickedFromTheCalendar() {
        val dialog = open(FEE, fee = true)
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
        assertEquals("01-02-2026" to 0, fields(dialog)[DATE].let { it.text to it.cursor })
        tapButton(dialog)
        assertEquals("2026-02-01", balance.saved.single().date)
        val again = open(null, fee = true)
        paste(again, DATE, "31-02-2026")
        assertTrue(UiNodes.find(again.window!!.decorView, "Выбрать дату")!!.click())
        settle()
        val today = LocalDate.now()
        val shown = (ShadowDialog.getLatestDialog() as DatePickerDialog).datePicker
        assertEquals("No date in the field: today", listOf(today.year, today.monthValue, today.dayOfMonth),
            listOf(shown.year, shown.month + 1, shown.dayOfMonth))
    }

    /**
     * Delete with the cursor at the very start of a field deletes what is after it, however the keyboard deletes (as
     * NumberField has it), and the form writes what is left.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val dialog = open(FEE, fee = true)
        val root = dialog.window!!.decorView
        tap(dialog, COINS)
        place(dialog, 0)
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf(".001", "001", "01"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start keeps the cursor there", left to 0, coins(dialog))
        }
        tap(dialog, NOTE)
        fields(dialog)[NOTE].place(0)
        settle()
        assertTrue(UiFields.delete(root, UiFields.Deleting.TEXT))
        settle()
        assertEquals("еть", fields(dialog)[NOTE].text)
        tapButton(dialog)
        assertEquals(listOf<Any>(-1.0, "еть"), balance.saved.single().let { listOf(it.quantity, it.note) })
    }

    /** What is wrong is said under the fields, the form stays open, and nothing is written until it is put right. */
    @Test fun whatIsWrongIsSaidAndNothingIsWritten() {
        val dialog = open(null, fee = true)
        fun said(after: () -> Unit): String {
            after()
            tapButton(dialog)
            assertTrue("The form stays open", dialog.isShowing)
            return error(dialog)
        }
        assertEquals("Nothing typed", "Укажите корректное количество монет.", said {})
        tap(dialog, COINS)
        assertEquals("A point alone", "Укажите корректное количество монет.", said { press(dialog, ".") })
        assertEquals("Zero", "Комиссия должна быть больше нуля.", said { press(dialog, "0") })
        press(dialog, "01")
        val dates = listOf(
            "31-02-2026" to "Укажите существующую календарную дату.",
            "15-03-20" to "Укажите дату в формате ДД-ММ-ГГГГ.",
            "" to "Укажите дату в формате ДД-ММ-ГГГГ.",
            "01-01-2099" to "Дата операции должна быть не позднее сегодняшнего дня.",
        )
        for ((date, error) in dates) assertEquals("The date «$date»", error, said { paste(dialog, DATE, date) })
        assertTrue("Nothing is written", balance.saved.isEmpty())
        paste(dialog, DATE, "15-03-2026")
        tapButton(dialog)
        assertEquals(listOf<Any>(-0.001, "2026-03-15"), balance.saved.single().let { listOf(it.quantity, it.date) })
        val adjustment = open(ADJUSTMENT, fee = false)
        paste(adjustment, COINS, "-0")
        tapButton(adjustment)
        val zero = "Количество операции должно быть ненулевым и не превышать 10¹⁵ по модулю."
        assertEquals(zero, error(adjustment))
        assertEquals("Nothing more is written", 1, balance.saved.size)
    }

    /**
     * Each form lets the keyboard open (a dialog without a text field in its view at first keeps it away from its
     * window: AlertController), fills the screen, and the keyboard shrinks it rather than covering the fields.
     */
    @Test fun theKeyboardCanOpenAndShrinksTheForm() {
        for ((existing, fee) in listOf(null to true, FEE to true, null to false, ADJUSTMENT to false)) {
            val window = open(existing, fee).window!!
            val flags = window.attributes.flags
            assertEquals("Window flags for $existing", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
            val resize = window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, resize)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.width)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.height)
            balance.dismissAll()
        }
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(
        UiDialogs.negative(dialog),
        UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog),
    ).map { button -> button.text.takeIf { button.shown } }

    /**
     * Each form offers «Отмена» and its own button, and nothing more: «Проверить разницу» for the actual balance,
     * «Сохранить» for the others; in English «Cancel», «Check the difference» and «Save».
     */
    @Test fun eachFormOffersCancelAndItsButton() {
        fun offered() = listOf(null to true, FEE to true, null to false, ADJUSTMENT to false).map { (existing, fee) ->
            buttons(open(existing, fee)).also { balance.dismissAll() }
        }
        val save = listOf("Отмена", "Сохранить", null)
        assertEquals(listOf(save, save, listOf("Отмена", "Проверить разницу", null), save), offered())
        AppLanguage.use(true)
        val english = listOf("Cancel", "Save", null)
        assertEquals(listOf(english, english, listOf("Cancel", "Check the difference", null), english), offered())
    }

    /** «Отмена» closes each form, what was typed in it written nowhere. */
    @Test fun cancelClosesTheFormAndWritesNothing() {
        for ((existing, fee) in listOf(null to true, null to false, ADJUSTMENT to false)) {
            val dialog = open(existing, fee)
            tap(dialog, COINS)
            press(dialog, "1")
            assertTrue(UiDialogs.negative(dialog).press())
            settle()
            assertFalse("«Отмена» closes the form for $existing", dialog.isShowing)
        }
        assertTrue("Nothing is written", balance.saved.isEmpty())
    }

    /** Each form is drawn by Compose (KitDialog), as the app's other dialogs are. */
    @Test fun theFormIsDrawnByCompose() {
        for ((existing, fee) in listOf(null to true, FEE to true, null to false, ADJUSTMENT to false)) {
            assertEquals("KitDialog for $existing", "KitDialog", open(existing, fee).javaClass.simpleName)
            balance.dismissAll()
        }
    }

    @Test fun inEnglishTheFormsSaySoToo() {
        AppLanguage.use(true)
        val fee = open(null, fee = true)
        assertEquals("Deduct a fee", UiDialogs.title(fee))
        val labels = listOf("Date, DD-MM-YYYY", "Choose date", "Coins to deduct, BTC", "Comment")
        assertTrue(texts(fee).toString(), texts(fee).containsAll(labels))
        assertEquals("Save", UiDialogs.positive(fee).text)
        assertEquals("Enter the number of coins.", preview(fee))
        tapButton(fee)
        assertEquals("Enter a valid number of coins.", error(fee))
        tap(fee, COINS)
        press(fee, "0.001")
        assertEquals("Now: 0.5 BTC\nChange: −0.001\nAfter the operation: 0.499", preview(fee))
        tapButton(fee)
        assertEquals(-0.001, balance.saved.single().quantity, 0.0)
        val actual = open(null, fee = false)
        assertEquals("Set the actual balance", UiDialogs.title(actual))
        assertTrue(texts(actual).toString(), texts(actual).contains("Actual balance, BTC"))
        assertEquals("Check the difference", UiDialogs.positive(actual).text)
        val adjustment = open(ADJUSTMENT, fee = false)
        assertEquals("Edit adjustment", UiDialogs.title(adjustment))
        assertTrue(texts(adjustment).toString(), texts(adjustment).contains("Quantity change with + or −, BTC"))
    }

    private companion object {
        const val DATE = 0
        const val COINS = 1
        const val NOTE = 2

        val TODAY_ISO: String = LocalDate.now().toString()
        val TODAY: String = Portfolio.displayDate(TODAY_ISO)

        /** How the line under the fields starts: the balance, or what to type, in Russian and English. */
        val PREVIEWS = listOf("Сейчас: ", "Укажите количество монет.", "Now: ", "Enter the number of coins.")

        /** Digits with a decimal point. */
        const val NUMBER_KEYBOARD = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        /** Digits with a decimal point and a sign. */
        const val SIGNED_KEYBOARD = NUMBER_KEYBOARD or InputType.TYPE_NUMBER_FLAG_SIGNED

        /** A random UUID, as a new operation's id is. */
        val NEW_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
