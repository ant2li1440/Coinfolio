package com.coinfolio.portfolio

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
import com.coinfolio.portfolio.CoinForms.Companion.INCOME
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
 * The income form (OperationForms.showIncome: staking, Earn, an airdrop), as the app shows it (full screen, shrunk by
 * the keyboard) on a phone in a hand (touch mode): «Начисление BTC» (new income) and «Изменить начисление». Bitcoin is
 * quoted today at $60,000. Four fields: the date (a keyboard of plain text, typed: no calendar), the coins received,
 * the price of one on the day (each digits with a decimal point) and where they came from. The price starts at today's
 * quote. Under the fields, the income (the coins times the price) and that it is their cost, as the numbers are typed.
 * «Сохранить» writes the income as typed (its value the coins times the price, the source without spaces at its ends),
 * a saved one under its own id; or it says what is wrong and writes nothing. In English the form says so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class IncomeFormTest {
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
     * Opens the form of the income [existing] (null: new income) on a phone in a hand (touch mode), its window drawn
     * after each layout as on a device ([WindowFrames]); returns it once shown.
     */
    private fun open(existing: Portfolio.BalanceOperation?): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.income(existing)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** The four text fields: the date ([DATE]), the coins ([COINS]), the price ([PRICE]), the source ([NOTE]). */
    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiDates.fields(dialog.window!!.decorView).also { assertEquals("Text fields", 4, it.size) }

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Where the cursor is in each field: null where it is not. */
    private fun cursors(dialog: Dialog): List<Int?> = fields(dialog).map { it.cursor }

    /** What is typed in the field [at], and where the cursor is in it. */
    private fun field(dialog: Dialog, at: Int): Pair<String, Int?> =
        fields(dialog)[at].let { it.text to it.cursor }

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its fields: the income and that it is the coins' cost; or what to type. */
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

    @Test fun incomeIsTypedAndWrittenAtItsValue() {
        val dialog = open(null)
        assertEquals("Начисление BTC", UiDialogs.title(dialog))
        val labels = listOf(
            "Дата", "Получено, BTC", "Цена за 1 BTC в день начисления, USD",
            "Источник (стейкинг, Earn, аирдроп)",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertTrue("A calendar", UiNodes.descriptions(dialog.window!!.decorView).contains("Выбрать дату"))
        assertEquals("Сохранить", UiDialogs.positive(dialog).text)
        assertEquals("Today, today's quote", listOf(TODAY, "", "60000.0", ""), typed(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null, null), cursors(dialog))
        assertEquals("Укажите количество и цену.", preview(dialog))
        tap(dialog, DATE)
        assertEquals("A tap puts the cursor in the day", 0, fields(dialog)[DATE].cursor)
        assertEquals("A keyboard of digits alone", InputType.TYPE_CLASS_NUMBER, keyboard(dialog))
        paste(dialog, DATE, "15-03-2026")
        tap(dialog, COINS)
        assertEquals("A tap gives the coins the cursor", 0, fields(dialog)[COINS].cursor)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "0.01")
        assertEquals("Доход: $600,00\nЭто же — себестоимость полученных монет.", preview(dialog))
        tap(dialog, PRICE)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        paste(dialog, PRICE, "62000")
        assertEquals("Доход: $620,00", preview(dialog).lines().first())
        tap(dialog, NOTE)
        assertEquals("A keyboard for plain text", InputType.TYPE_CLASS_TEXT, keyboard(dialog))
        press(dialog, "стейкинг ")
        save(dialog)
        val written = coin.saved.single()
        assertTrue("A new id: ${written.id}", written.id.matches(NEW_ID))
        val income =
            Portfolio.BalanceOperation.income(written.id, COIN, 0.01, 62_000.0, 620.0, "2026-03-15", "стейкинг")
        assertWrote(income, written)
        assertFalse("The form closes", dialog.isShowing)
    }

    @Test fun savedIncomeShowsWhatItHoldsAndIsWrittenUnderItsId() {
        val dialog = open(INCOME)
        assertEquals("Изменить начисление", UiDialogs.title(dialog))
        val held = listOf("15-03-2026", "0.02", "50000.0", "Earn")
        assertEquals("What it holds, not today's quote", held, typed(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null, null), cursors(dialog))
        assertEquals("Доход: $1 000,00\nЭто же — себестоимость полученных монет.", preview(dialog))
        tap(dialog, COINS)
        assertEquals("A tap puts the cursor after the coins", "0.02" to 4, field(dialog, COINS))
        press(dialog, "5")
        assertEquals("Доход: $1 250,00", preview(dialog).lines().first())
        tap(dialog, NOTE)
        assertEquals("A tap puts the cursor after the source", "Earn".length, fields(dialog)[NOTE].cursor)
        press(dialog, " Flexible")
        save(dialog)
        val income = Portfolio.BalanceOperation.income("inc1", COIN, 0.025, 50_000.0, 1_250.0, "2026-03-15",
            "Earn Flexible")
        assertWrote(income, coin.saved.single())
    }

    /**
     * Each number takes from the keyboard what a number is typed with: digits and one point, typed as a comma too. A
     * letter, a space, a minus or a second mark is not typed, the cursor staying where it was.
     */
    @Test fun theNumbersKeepTheDigitsAndOnePointOfWhatIsTyped() {
        val dialog = open(null)
        tap(dialog, COINS)
        press(dialog, "0-.1.5x")
        assertEquals("0.15" to 4, field(dialog, COINS))
        tap(dialog, PRICE)
        place(dialog, PRICE, 2)
        press(dialog, "a-, ")
        assertEquals("Nothing typed, the cursor where it was", "60000.0" to 2, field(dialog, PRICE))
        press(dialog, "1")
        assertEquals("A digit is typed where the cursor is", "601000.0" to 3, field(dialog, PRICE))
    }

    /**
     * Delete with the cursor at the very start of a field deletes what is after it, however the keyboard deletes (as
     * NumberField has it), and the form writes what is left.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val dialog = open(INCOME)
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
        assertEquals("arn", fields(dialog)[NOTE].text)
        save(dialog)
        assertEquals(listOf<Any>(0.0, 0.0, "arn"), coin.saved.single().let { listOf(it.price, it.proceeds, it.note) })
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
        assertEquals("Nothing typed", "Проверьте количество и цену.", said {})
        tap(dialog, COINS)
        assertEquals("A point alone", "Проверьте количество и цену.", said { press(dialog, ".") })
        val zero = "Количество операции должно быть ненулевым и не превышать 10¹⁵ по модулю."
        assertEquals("Zero", zero, said { press(dialog, "0") })
        press(dialog, "1")
        val dates = listOf(
            "31-02-2026" to "Укажите существующую календарную дату.",
            "15-03-20" to UiDates.NO_DATE,
            "01-01-2099" to UiDates.NO_DATE,
            UiDates.tomorrow("Дата операции должна быть не позднее сегодняшнего дня."),
        )
        for ((date, error) in dates) assertEquals("The date «$date»", error, said { paste(dialog, DATE, date) })
        assertEquals("No price", "Проверьте количество и цену.", said { paste(dialog, PRICE, "") })
        assertTrue("Nothing is written", coin.saved.isEmpty())
        paste(dialog, DATE, "15-03-2026")
        paste(dialog, PRICE, "60000")
        save(dialog)
        assertEquals(listOf(0.01, 600.0), coin.saved.single().let { listOf(it.quantity, it.proceeds) })
    }

    /**
     * The form lets the keyboard open (a dialog without a text field in its view at first keeps it away from its
     * window: AlertController), fills the screen, and the keyboard shrinks it rather than covering the fields.
     */
    @Test fun theKeyboardCanOpenAndShrinksTheForm() {
        for (existing in listOf(null, INCOME)) {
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
        tap(dialog, COINS)
        press(dialog, "0.01")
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
        assertEquals("Income BTC", UiDialogs.title(dialog))
        val labels = listOf(
            "Date", "Received, BTC", "Price per 1 BTC on the income day, USD",
            "Source (staking, Earn, airdrop)",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertEquals("Save", UiDialogs.positive(dialog).text)
        assertEquals("Enter the quantity and price.", preview(dialog))
        save(dialog)
        assertEquals("Check the quantity and price.", error(dialog))
        tap(dialog, COINS)
        press(dialog, "0.01")
        assertEquals("Income: $600.00\nThis is also the cost basis of the received coins.", preview(dialog))
        save(dialog)
        assertEquals(0.01, coin.saved.single().quantity, 0.0)
        val edited = open(INCOME)
        assertEquals("Edit income", UiDialogs.title(edited))
    }

    private companion object {
        const val DATE = 0
        const val COINS = 1
        const val PRICE = 2
        const val NOTE = 3

        val TODAY: String = Portfolio.displayDate(LocalDate.now().toString())

        /** How the line under the fields starts: the income, or what to type, in Russian and English. */
        val PREVIEWS = listOf("Доход: ", "Укажите количество и цену.", "Income: ", "Enter the quantity and price.")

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
