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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.CoinForms.Companion.PURCHASE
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
 * The purchase form (PurchaseForm.showPurchaseFor: «Добавить покупку», «Изменить покупку»), as the app shows it (full
 * screen, shrunk by the keyboard) on a phone in a hand (touch mode). Bitcoin is the coin on screen. Under the heading
 * and the coin, four rows, each an icon, a label and a field: the date (a keyboard of plain text, its hint the format,
 * with a calendar beside it), the price of one coin, the coins bought and what was paid with the fees (each digits with
 * a decimal point). A tap on a row or its label gives its field the cursor after its text. What was paid follows the
 * price times the coins as they are typed, until it is typed over (a saved purchase's is typed over from the start);
 * «Подставить цену × количество» has it follow again. Under the rows, the price times the coins and the difference from
 * what was paid. «✓  Добавить» («✓  Сохранить» for a saved one) writes the purchase, under a new id or its own; or it
 * says what is wrong and writes nothing. «Отмена» and the back arrow close the form, writing nothing. In English the
 * form says so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class PurchaseFormTest {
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
     * Opens the form of [existing] (null: a new purchase) on a phone in a hand (touch mode), its window drawn after
     * each layout as on a device ([WindowFrames]); returns it once shown.
     */
    private fun open(existing: Portfolio.Purchase? = null): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        coin.purchase(existing)
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** The four text fields: the date ([DATE]), the price ([PRICE]), the coins ([COINS]) and what was paid ([PAID]). */
    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 4, it.size) }

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Where the cursor is in each field: null where it is not. */
    private fun cursors(dialog: Dialog): List<Int?> = fields(dialog).map { it.cursor }

    /** What is typed in the field [at], and where the cursor is in it. */
    private fun field(dialog: Dialog, at: Int): Pair<String, Int?> = fields(dialog)[at].let { it.text to it.cursor }

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its rows: the price times the coins and the difference; empty before both are typed. */
    private fun sum(dialog: Dialog): String =
        texts(dialog).singleOrNull { text -> SUMS.any { text.startsWith(it) } }.orEmpty()

    /** The line above the form's buttons that says what is wrong: empty when nothing is. */
    private fun error(dialog: Dialog, cancel: String = "Отмена", follow: String = FOLLOW): String =
        texts(dialog).let { it[it.indexOf(cancel) - 1] }.takeIf { it != follow }.orEmpty()

    /** A finger's tap on the form at [x], [y] on screen. */
    private fun touch(dialog: Dialog, x: Float, y: Float) {
        val root = dialog.window!!.decorView
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x - origin[0], y - origin[1], 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    /** A finger's tap in the middle of the form's field [at]. */
    private fun tap(dialog: Dialog, at: Int) =
        fields(dialog)[at].bounds.let { touch(dialog, it.exactCenterX(), it.exactCenterY()) }

    /**
     * A finger's tap on the label [label] of a row: on its text, or [beside] it on the row's icon (15dp to the left of
     * the label, on the row and not on a field).
     */
    private fun tapLabel(dialog: Dialog, label: String, beside: Boolean = false) {
        val bounds = UiNodes.texts(dialog.window!!.decorView).single { it.value == label }.bounds
        val x = if (beside) bounds.left - activity.resources.displayMetrics.density * ICON_DP else bounds.exactCenterX()
        touch(dialog, x, bounds.exactCenterY())
    }

    /** Taps what a screen reader calls [named]: a label, a button, an icon. */
    private fun press(dialog: Dialog, named: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
    }

    /** Types [keys] at the cursor one key at a time, as the system's keyboard types them, the form drawn after each. */
    private fun type(dialog: Dialog, keys: String) {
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

    /** Taps the form's «✓  Добавить» or «✓  Сохранить» ([named]). */
    private fun save(dialog: Dialog, named: String = "✓  Добавить") = press(dialog, named)

    /** What [purchase] holds. */
    private fun bought(purchase: Portfolio.Purchase): List<Any> =
        listOf(purchase.id, purchase.coin, purchase.quantity, purchase.price, purchase.date, purchase.invested)

    @Test fun aPurchaseIsTypedAndWritten() {
        val dialog = open()
        val labels = listOf(
            "Добавить покупку", "Bitcoin · BTC", "Дата покупки", "Цена за 1 BTC (USD)", "Количество (BTC)",
            "Вложено с комиссией (USD)", FOLLOW, "Отмена", "✓  Добавить",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        val icons = UiNodes.descriptions(dialog.window!!.decorView)
        assertTrue(icons.toString(), icons.containsAll(listOf("Закрыть форму", "Выбрать дату")))
        assertEquals("Today, nothing else", listOf(TODAY, "", "", ""), typed(dialog))
        assertEquals("The date's hint", listOf("", "", "", ""), fields(dialog).map { it.hint })
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null, null), cursors(dialog))
        assertEquals("Nothing under the rows", "", sum(dialog))
        tap(dialog, DATE)
        assertEquals("A tap puts the cursor after the date", TODAY.length, fields(dialog)[DATE].cursor)
        assertEquals("A keyboard of digits: the dashes are the field's", InputType.TYPE_CLASS_NUMBER, keyboard(dialog))
        paste(dialog, DATE, "20-05-2026")
        tap(dialog, PRICE)
        assertEquals("A tap gives the price the cursor", 0, fields(dialog)[PRICE].cursor)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        type(dialog, "60000")
        assertEquals("No coins yet: nothing paid, nothing under the rows", "", fields(dialog)[PAID].text)
        assertEquals("", sum(dialog))
        tap(dialog, COINS)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        type(dialog, "0.1")
        assertEquals("The price times the coins", "6000.0", fields(dialog)[PAID].text)
        assertEquals("Цена × количество: $6 000,00\nРазница с вложенной суммой: $0,00", sum(dialog))
        tap(dialog, PAID)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        paste(dialog, PAID, "6010")
        assertEquals("Цена × количество: $6 000,00\nРазница с вложенной суммой: $10,00", sum(dialog))
        save(dialog)
        val purchase = coin.purchases.single()
        assertTrue("A new id: ${purchase.id}", purchase.id.matches(NEW_ID))
        val written = Portfolio.Purchase(purchase.id, COIN, 0.1, 60_000.0, "2026-05-20", 6_010.0)
        assertEquals(bought(written), bought(purchase))
        assertTrue("Nothing else is written", coin.saved.isEmpty() && coin.swaps.isEmpty())
        assertFalse("The form closes", dialog.isShowing)
    }

    /**
     * What was paid is the price times the coins, as either is typed (as Double.toString writes it), until it is typed
     * over: then it stays as typed, and the difference is counted from it. «Подставить цену × количество» has it
     * follow again.
     */
    @Test fun whatWasPaidFollowsThePriceTimesTheCoinsUntilTypedOver() {
        val dialog = open()
        tap(dialog, PRICE)
        type(dialog, "3")
        tap(dialog, COINS)
        type(dialog, "0.3")
        assertEquals("As Double.toString writes it", "0.8999999999999999", fields(dialog)[PAID].text)
        paste(dialog, COINS, "2")
        assertEquals("6.0", fields(dialog)[PAID].text)
        assertEquals("Цена × количество: $6,00\nРазница с вложенной суммой: $0,00", sum(dialog))
        tap(dialog, PAID)
        paste(dialog, PAID, "5.5")
        tap(dialog, COINS)
        paste(dialog, COINS, "4")
        assertEquals("Typed over: it stays", "5.5", fields(dialog)[PAID].text)
        assertEquals("Цена × количество: $12,00\nРазница с вложенной суммой: −$6,50", sum(dialog))
        press(dialog, FOLLOW)
        assertEquals("It follows again", "12.0", fields(dialog)[PAID].text)
        paste(dialog, COINS, "5")
        assertEquals("15.0", fields(dialog)[PAID].text)
        assertEquals("Цена × количество: $15,00\nРазница с вложенной суммой: $0,00", sum(dialog))
        tap(dialog, PRICE)
        paste(dialog, PRICE, "4")
        assertEquals("It follows the price too", "20.0", fields(dialog)[PAID].text)
        assertEquals("Цена × количество: $20,00\nРазница с вложенной суммой: $0,00", sum(dialog))
    }

    /**
     * A saved purchase opens with what it holds (its numbers as Double.toString writes them), what was paid typed over
     * from the start (it does not follow the price and the coins), and is written under its own id.
     */
    @Test fun aSavedPurchaseOpensWithWhatItHoldsAndIsWrittenUnderItsId() {
        val dialog = open(PURCHASE)
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(listOf("Изменить покупку", "✓  Сохранить")))
        assertFalse(texts(dialog).contains("Добавить покупку"))
        assertEquals(listOf("15-03-2026", "50000.0", "0.1", "5010.0"), typed(dialog))
        assertEquals("Цена × количество: $5 000,00\nРазница с вложенной суммой: $10,00", sum(dialog))
        assertEquals("No cursor in a field as the form opens", listOf(null, null, null, null), cursors(dialog))
        tap(dialog, COINS)
        assertEquals("A tap puts the cursor after the coins", 3, fields(dialog)[COINS].cursor)
        paste(dialog, COINS, "0.2")
        assertEquals("What was paid stays", "5010.0", fields(dialog)[PAID].text)
        assertEquals("Цена × количество: $10 000,00\nРазница с вложенной суммой: −$4 990,00", sum(dialog))
        paste(dialog, PAID, "10020")
        save(dialog, "✓  Сохранить")
        assertEquals(
            bought(Portfolio.Purchase("buy1", COIN, 0.2, 50_000.0, "2026-03-15", 10_020.0)),
            bought(coin.purchases.single()),
        )
        assertFalse("The form closes", dialog.isShowing)
    }

    /**
     * A tap on a row's label, or on its icon beside the label, gives its field the cursor after what is typed: also
     * when the field has the cursor already, elsewhere in its text.
     */
    @Test fun aTapOnALabelOrItsRowGivesItsFieldTheCursorAfterItsText() {
        val dialog = open(PURCHASE)
        tapLabel(dialog, "Цена за 1 BTC (USD)")
        assertEquals(listOf(null, "50000.0".length, null, null), cursors(dialog))
        tapLabel(dialog, "Вложено с комиссией (USD)")
        assertEquals(listOf(null, null, null, "5010.0".length), cursors(dialog))
        tapLabel(dialog, "Количество (BTC)", beside = true)
        assertEquals("On the row's icon", listOf(null, null, "0.1".length, null), cursors(dialog))
        tapLabel(dialog, "Дата покупки")
        assertEquals(listOf("15-03-2026".length, null, null, null), cursors(dialog))
        place(dialog, DATE, 0)
        assertEquals(listOf(0, null, null, null), cursors(dialog))
        tapLabel(dialog, "Дата покупки")
        assertEquals("Its field had the cursor", listOf("15-03-2026".length, null, null, null), cursors(dialog))
    }

    /**
     * «Выбрать дату» opens the calendar on the date typed, none later than today; the day chosen there is put in the
     * date's field. With a date that is not one, the calendar opens on today.
     */
    @Test fun theCalendarOpensOnTheDateTypedAndPutsTheDayChosen() {
        val dialog = open(PURCHASE)
        press(dialog, "Выбрать дату")
        val calendar = ShadowDialog.getLatestDialog() as DatePickerDialog
        assertTrue("The calendar opens", calendar.isShowing)
        val picker = calendar.datePicker
        assertEquals("On the date typed", listOf(2026, 2, 15), listOf(picker.year, picker.month, picker.dayOfMonth))
        assertTrue("None later than today", picker.maxDate >= System.currentTimeMillis() - DAY_MS)
        calendar.updateDate(2026, 4, 20)
        calendar.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertEquals("20-05-2026", fields(dialog)[DATE].text)
        paste(dialog, DATE, "не дата")
        press(dialog, "Выбрать дату")
        val today = (ShadowDialog.getLatestDialog() as DatePickerDialog).datePicker
        val now = LocalDate.now()
        assertEquals(
            "Not a date: on today",
            listOf(now.year, now.monthValue - 1, now.dayOfMonth),
            listOf(today.year, today.month, today.dayOfMonth),
        )
    }

    /**
     * Each number takes from the keyboard what a number is typed with: digits and one point. A letter, a space, a comma
     * or a minus is not typed, the cursor staying where it was.
     */
    @Test fun theNumbersKeepTheDigitsAndOnePointOfWhatIsTyped() {
        val dialog = open()
        tap(dialog, PRICE)
        type(dialog, "6-0.0.5x")
        assertEquals("60.05" to 5, field(dialog, PRICE))
        tap(dialog, COINS)
        type(dialog, "2,a 5")
        assertEquals("25" to 2, field(dialog, COINS))
        tap(dialog, PAID)
        place(dialog, PAID, 2)
        type(dialog, "a-, ")
        assertEquals("Nothing typed, the cursor where it was", "1501.25" to 2, field(dialog, PAID))
        type(dialog, "1")
        assertEquals("A digit is typed where the cursor is", "15101.25" to 3, field(dialog, PAID))
    }

    /** Delete with the cursor at the very start of a field deletes what is after it, however the keyboard deletes. */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val dialog = open()
        val root = dialog.window!!.decorView
        tap(dialog, COINS)
        type(dialog, "100.15")
        place(dialog, COINS, 0)
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("00.15", "0.15", ".15"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start keeps the cursor there", left to 0, field(dialog, COINS))
        }
    }

    /**
     * The date is typed in digits alone: the field puts the dashes in and takes each away with its digit, so a day
     * deleted is typed again as two digits; a date pasted year first is turned day first.
     */
    @Test fun theDateIsTypedInDigitsAndTheFieldPutsTheDashesIn() {
        val dialog = open()
        val root = dialog.window!!.decorView
        fun delete(times: Int) = repeat(times) {
            assertTrue("A field has the cursor", UiFields.delete(root, UiFields.Deleting.TEXT))
            settle()
        }
        paste(dialog, DATE, "26-12-2026")
        tap(dialog, DATE)
        place(dialog, DATE, "26-".length)
        delete(2)
        assertEquals("The day is deleted, its dash with its last digit", "12-20-26" to 0, field(dialog, DATE))
        type(dialog, "20")
        assertEquals("The day typed again, no dash typed", "20-12-2026" to 3, field(dialog, DATE))
        type(dialog, "05")
        assertEquals("In a whole date digits take the next ones' place", "20-05-2026" to 6, field(dialog, DATE))
        place(dialog, DATE, "20-05-2026".length)
        delete(DATE_DIGITS)
        assertEquals("Eight deletes delete the eight digits and the dashes", "" to 0, field(dialog, DATE))
        assertEquals("An empty date shows its hint", "ДД-ММ-ГГГГ", fields(dialog)[DATE].hint)
        type(dialog, "20052026")
        assertEquals("20-05-2026" to 10, field(dialog, DATE))
        paste(dialog, DATE, "2026-05-21")
        assertEquals("21-05-2026", fields(dialog)[DATE].text)
        paste(dialog, PRICE, "60000")
        paste(dialog, COINS, "0.1")
        save(dialog)
        assertEquals("2026-05-21", coin.purchases.single().date)
    }

    /** What is wrong is said above the buttons, the form stays open, and nothing is written until it is put right. */
    @Test fun whatIsWrongIsSaidAndNothingIsWritten() {
        val dialog = open()
        fun said(after: () -> Unit): String {
            after()
            save(dialog)
            assertTrue("The form stays open", dialog.isShowing)
            return error(dialog)
        }
        val numbers = "Укажите корректную цену, количество и вложенную сумму."
        assertEquals("Nothing typed", numbers, said {})
        tap(dialog, PRICE)
        assertEquals("No coins", numbers, said { type(dialog, "60000") })
        tap(dialog, COINS)
        val none = "Количество должно быть больше нуля и не превышать 10¹⁵."
        assertEquals("No coins bought", none, said { type(dialog, "0") })
        type(dialog, ".1")
        assertEquals("Nothing paid", numbers, said { paste(dialog, PAID, "") })
        paste(dialog, PAID, "6010")
        val dates = listOf(
            "31-02-2026" to "Укажите существующую календарную дату.",
            "15-03-20" to "Укажите дату в формате ДД-ММ-ГГГГ.",
            "01-01-2099" to "Дата покупки должна быть не позднее сегодняшнего дня.",
        )
        for ((date, error) in dates) assertEquals("The date «$date»", error, said { paste(dialog, DATE, date) })
        assertEquals("No date", "Укажите дату в формате ДД-ММ-ГГГГ.", said { paste(dialog, DATE, "") })
        assertEquals("An empty date shows its hint", "ДД-ММ-ГГГГ", fields(dialog)[DATE].hint)
        assertTrue("Nothing is written", coin.purchases.isEmpty())
        paste(dialog, DATE, "20-05-2026")
        save(dialog)
        assertEquals(listOf(0.1, 60_000.0, 6_010.0), coin.purchases.single().let {
            listOf(it.quantity, it.price, it.invested)
        })
    }

    /** What is wrong is told to a screen reader as it comes (a polite live region), as its TextView's was. */
    @Test fun whatIsWrongIsToldToAScreenReaderAsItComes() {
        val dialog = open()
        save(dialog)
        val numbers = "Укажите корректную цену, количество и вложенную сумму."
        assertEquals(numbers, error(dialog))
        val regions = mutableListOf<LiveRegionMode?>()
        UiNodes.walk(dialog.window!!.decorView, { _, node ->
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ")
            if (text == numbers) regions += node.config.getOrNull(SemanticsProperties.LiveRegion)
        }) { }
        assertEquals(listOf(LiveRegionMode.Polite), regions)
    }

    /** «Отмена» and the back arrow («Закрыть форму») close the form, writing nothing. */
    @Test fun cancelAndBackCloseWritingNothing() {
        for (way in listOf("Отмена", "Закрыть форму")) {
            val dialog = open(PURCHASE)
            paste(dialog, COINS, "0.2")
            press(dialog, way)
            assertFalse("«$way» closes the form", dialog.isShowing)
        }
        assertTrue("Nothing is written", coin.purchases.isEmpty())
    }

    /**
     * The form fills the screen, lets the keyboard open, and the keyboard shrinks it rather than covering the fields;
     * the keyboard is not shown as it opens.
     */
    @Test fun theKeyboardCanOpenAndShrinksTheForm() {
        val window = open().window!!
        val flags = window.attributes.flags
        assertEquals("Window flags", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
        val mode = window.attributes.softInputMode
        val resize = mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, resize)
        val state = mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN, state)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.height)
    }

    @Test fun inEnglishTheFormSaysSoToo() {
        AppLanguage.use(true)
        val dialog = open()
        val labels = listOf(
            "Add purchase", "Bitcoin · BTC", "Purchase date", "Price per 1 BTC (USD)", "Quantity (BTC)",
            "Invested incl. fee (USD)", "Use price × quantity", "Cancel", "✓  Add",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        val icons = UiNodes.descriptions(dialog.window!!.decorView)
        assertTrue(icons.toString(), icons.containsAll(listOf("Close form", "Choose date")))
        save(dialog, "✓  Add")
        assertEquals(
            "Enter a valid price, quantity and invested amount.",
            error(dialog, "Cancel", "Use price × quantity"),
        )
        tap(dialog, PRICE)
        type(dialog, "60000")
        tap(dialog, COINS)
        type(dialog, "0.1")
        assertEquals("Price × quantity: $6,000.00\nDifference from invested amount: $0.00", sum(dialog))
        paste(dialog, DATE, "")
        assertEquals("The date's hint", "DD-MM-YYYY", fields(dialog)[DATE].hint)
    }

    private companion object {
        /** The digits of a date: a delete at its end for each deletes all of it, dashes and all. */
        const val DATE_DIGITS = 8
        const val DATE = 0
        const val PRICE = 1
        const val COINS = 2
        const val PAID = 3

        val TODAY: String = Portfolio.displayDate(LocalDate.now().toString())

        /** The button that has what was paid follow the price times the coins again. */
        const val FOLLOW = "Подставить цену × количество"

        /** How the line under the rows starts, in Russian and English. */
        val SUMS = listOf("Цена × количество: ", "Price × quantity: ")

        /** Digits with a decimal point. */
        const val NUMBER_KEYBOARD = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        /** A new purchase's id: a random UUID. */
        val NEW_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

        /** How far left of a row's label its icon is. */
        const val ICON_DP = 15

        const val DAY_MS = 86_400_000L
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
