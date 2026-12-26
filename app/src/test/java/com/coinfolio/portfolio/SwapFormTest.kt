package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.CoinForms.Companion.COIN
import com.coinfolio.portfolio.data.DayPrice
import com.coinfolio.portfolio.data.DayPriceSearch
import com.coinfolio.portfolio.domain.Portfolio
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.test.StandardTestDispatcher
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
 * The swap form (OperationForms.showSwap: «Обмен BTC», Bitcoin given for another coin), as the app shows it (full
 * screen, shrunk by the keyboard) on a phone in a hand (touch mode). 0.5 BTC is held at a cost of $20,000 and quoted
 * today at $60,000. Five fields: the date (a keyboard of plain text, typed: no calendar), the coins given, the price
 * of the coin received, the coins received and the trade's value (each digits with a decimal point); between the
 * given and the price, a button that opens the coin picker for the coin received, then names it and puts it in the
 * received field's hint. The value follows the coins given at today's quote until it is typed over. The price follows
 * the day of the swap (today's is the portfolio's quote, another day's that day's close, looked up) until it or the
 * coins received are typed; of the price and the coins received, the one not typed is worked out from the other and
 * the value, and the line under the price says which. Under the fields, what is left of the coins
 * given, the profit on them (the value less their average cost) and, once the coin received is chosen, its cost (the
 * value). «Сохранить» writes the sale of the coins given and the purchase of the coins received under one new id, each
 * at the value; or it says what is wrong and writes nothing. In English the form says so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class SwapFormTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val coin = CoinForms(activity)

    @Before fun russianInDollars() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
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
    private fun settle() {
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
    private fun open(): Dialog {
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
    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 5, it.size) }

    /** What the line under the price says: the text after the price's label. */
    private fun priceNote(dialog: Dialog): String =
        texts(dialog).let { all -> all[all.indexOfFirst { it in PRICE_LABELS } + 1] }

    private fun typed(dialog: Dialog): List<String> = fields(dialog).map { it.text }

    /** Where the cursor is in each field: null where it is not. */
    private fun cursors(dialog: Dialog): List<Int?> = fields(dialog).map { it.cursor }

    /** What is typed in the field [at], and where the cursor is in it. */
    private fun field(dialog: Dialog, at: Int): Pair<String, Int?> =
        fields(dialog)[at].let { it.text to it.cursor }

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** What the form says under its fields: what is left, the profit, the coin received's cost; or what to type. */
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

    /** Taps the button [named] (it opens the coin picker), then chooses the coin [id] there. */
    private fun choose(dialog: Dialog, named: String, id: String) {
        assertTrue("«$named» is tapped", UiNodes.find(dialog.window!!.decorView, named)!!.click())
        settle()
        assertTrue("The coin picker opens", coin.choosingCoin)
        coin.pick(id)
        settle()
    }

    /** Taps the form's «Сохранить». */
    private fun save(dialog: Dialog) {
        UiDialogs.positive(dialog).press()
        settle()
    }

    /** What [purchase] holds. */
    private fun bought(purchase: Portfolio.Purchase): List<Any> =
        listOf(purchase.id, purchase.coin, purchase.quantity, purchase.price, purchase.date, purchase.invested)

    /** What [sale] holds. */
    private fun sold(sale: Portfolio.BalanceOperation): List<Any> =
        listOf(sale.id, sale.coin, sale.type, sale.quantity, sale.price, sale.proceeds, sale.date, sale.note)

    @Test fun aSwapIsTypedAndWrittenAsASaleAndAPurchaseUnderOneId() {
        val dialog = open()
        assertEquals("Обмен BTC", UiDialogs.title(dialog))
        val labels = listOf(
            "Отдаёте BTC", "Дата, ДД-ММ-ГГГГ", "Отдано, BTC", "Выбрать монету, которую получаете",
            "Цена получаемой монеты, USD", "Получено монет", "Стоимость сделки, USD",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertFalse("No calendar: the date is typed", texts(dialog).contains("Выбрать дату"))
        assertEquals("Сохранить", UiDialogs.positive(dialog).text)
        assertEquals("Today, nothing else", listOf(TODAY, "", "", "", ""), typed(dialog))
        assertEquals("No hint before a coin is chosen", listOf("", "", "", "", ""), fields(dialog).map { it.hint })
        assertTrue("No cursor in a field as the form opens", cursors(dialog).all { it == null })
        assertEquals("Цена подставится по дате обмена, когда будет выбрана монета.", priceNote(dialog))
        assertEquals("Укажите количества и стоимость сделки.", preview(dialog))
        tap(dialog, DATE)
        assertEquals("A tap puts the cursor after the date", TODAY.length, fields(dialog)[DATE].cursor)
        assertEquals("A keyboard of digits: the dashes are the field's", InputType.TYPE_CLASS_NUMBER, keyboard(dialog))
        paste(dialog, DATE, "20-05-2026")
        tap(dialog, GIVEN)
        assertEquals("A tap gives the coins given the cursor", 0, fields(dialog)[GIVEN].cursor)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "0.1")
        assertEquals("The coins given at today's quote", "6000.00", fields(dialog)[VALUE].text)
        assertEquals("Остаток BTC: 0,5 → 0,4\nПрибыль по BTC при обмене: +$2\u202F000,00", preview(dialog))
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Получаете: ETH"))
        assertEquals("The coin received in the hint", "Получено, ETH", fields(dialog)[RECEIVED].hint)
        assertTrue("Its label stays", texts(dialog).contains("Получено монет"))
        assertEquals("Its price that day is asked for", "Ищем цену ETH на 20-05-2026…", priceNote(dialog))
        assertEquals(
            "Остаток BTC: 0,5 → 0,4\nПрибыль по BTC при обмене: +$2\u202F000,00\nСебестоимость ETH: $6\u202F000,00",
            preview(dialog),
        )
        tap(dialog, RECEIVED)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "2")
        assertEquals("Typed: no hint", "", fields(dialog)[RECEIVED].hint)
        assertEquals("The price is the deal's", "3000", fields(dialog)[PRICE].text)
        assertEquals("Цена по сделке: стоимость, делённая на полученное количество.", priceNote(dialog))
        tap(dialog, VALUE)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        paste(dialog, VALUE, "6800")
        assertEquals(
            "Остаток BTC: 0,5 → 0,4\nПрибыль по BTC при обмене: +$2\u202F800,00\nСебестоимость ETH: $6\u202F800,00",
            preview(dialog),
        )
        assertEquals("The price follows the value", "3400", fields(dialog)[PRICE].text)
        save(dialog)
        val (purchase, sale) = coin.swaps.single()
        val id = sale.id
        assertTrue("A new swap id: $id", id.matches(SWAP_ID))
        assertEquals("Under one id", id, purchase.id)
        assertEquals(bought(Portfolio.Purchase(id, "ethereum", 2.0, 3_400.0, "2026-05-20", 6_800.0)), bought(purchase))
        val given = Portfolio.BalanceOperation.sale(id, COIN, 0.1, 68_000.0, 6_800.0, "2026-05-20", "на ETH")
        assertEquals(sold(given), sold(sale))
        assertTrue("Nothing else is written", coin.saved.isEmpty())
        assertFalse("The form closes", dialog.isShowing)
    }

    /**
     * The value is the coins given at today's quote, in cents, as they are typed, until it is typed over: then it stays
     * as typed, and the profit is counted from it.
     */
    @Test fun theValueFollowsTheCoinsGivenUntilTypedOver() {
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0")
        assertEquals("0.00", fields(dialog)[VALUE].text)
        press(dialog, ".15")
        assertEquals("9000.00", fields(dialog)[VALUE].text)
        assertEquals("Остаток BTC: 0,5 → 0,35\nПрибыль по BTC при обмене: +$3\u202F000,00", preview(dialog))
        paste(dialog, GIVEN, "0.123456")
        assertEquals("In cents", "7407.36", fields(dialog)[VALUE].text)
        tap(dialog, VALUE)
        paste(dialog, VALUE, "8000")
        tap(dialog, GIVEN)
        paste(dialog, GIVEN, "0.25")
        assertEquals("Typed over: it stays", "8000", fields(dialog)[VALUE].text)
        assertEquals("Остаток BTC: 0,5 → 0,25\nПрибыль по BTC при обмене: −$2\u202F000,00", preview(dialog))
    }

    /**
     * Each number takes from the keyboard what a number is typed with: digits and one point. A letter, a space, a comma
     * or a minus is not typed, the cursor staying where it was.
     */
    @Test fun theNumbersKeepTheDigitsAndOnePointOfWhatIsTyped() {
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0-.1.5x")
        assertEquals("0.15" to 4, field(dialog, GIVEN))
        tap(dialog, RECEIVED)
        press(dialog, "2,a 5")
        assertEquals("25" to 2, field(dialog, RECEIVED))
        tap(dialog, VALUE)
        place(dialog, VALUE, 2)
        press(dialog, "a-, ")
        assertEquals("Nothing typed, the cursor where it was", "9000.00" to 2, field(dialog, VALUE))
        press(dialog, "1")
        assertEquals("A digit is typed where the cursor is", "90100.00" to 3, field(dialog, VALUE))
    }

    /**
     * Delete with the cursor at the very start of a field deletes what is after it, however the keyboard deletes (as
     * NumberField has it); the value follows what is left of the coins given.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val dialog = open()
        val root = dialog.window!!.decorView
        tap(dialog, GIVEN)
        press(dialog, "100.15")
        place(dialog, GIVEN, 0)
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("00.15", "0.15", ".15"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start keeps the cursor there", left to 0, field(dialog, GIVEN))
        }
        assertEquals("The value follows", "9000.00", fields(dialog)[VALUE].text)
    }

    /** What is wrong is said under the fields, the form stays open, and nothing is written until it is put right. */
    @Test fun whatIsWrongIsSaidAndNothingIsWritten() {
        val dialog = open()
        fun said(after: () -> Unit): String {
            after()
            save(dialog)
            assertTrue("The form stays open", dialog.isShowing)
            return error(dialog)
        }
        assertEquals("No coin chosen", "Выберите монету, которую получаете.", said {})
        val same = said { choose(dialog, "Выбрать монету, которую получаете", COIN) }
        assertEquals("The coin given chosen", "Выберите другую монету.", same)
        assertEquals("Получено, BTC", fields(dialog)[RECEIVED].hint)
        val nothing = said { choose(dialog, "Получаете: BTC", "ethereum") }
        assertEquals("Nothing typed", "Укажите, сколько BTC отдано.", nothing)
        assertEquals("Another coin chosen", "Получено, ETH", fields(dialog)[RECEIVED].hint)
        tap(dialog, GIVEN)
        val unreceived = said { press(dialog, "0") }
        assertEquals(
            "Nothing received",
            "Укажите, сколько ETH получено, или цену ETH: тогда количество посчитается само.",
            unreceived,
        )
        tap(dialog, RECEIVED)
        assertEquals("None given", "Количества должны быть больше нуля.", said { press(dialog, "2") })
        tap(dialog, GIVEN)
        press(dialog, ".1")
        assertEquals("No value", "Укажите стоимость сделки.", said { paste(dialog, VALUE, "") })
        paste(dialog, VALUE, "6800")
        val dates = listOf(
            "31-02-2026" to "Укажите существующую календарную дату.",
            "15-03-20" to "Укажите дату в формате ДД-ММ-ГГГГ.",
            "01-01-2099" to "Дата операции должна быть не позднее сегодняшнего дня.",
        )
        for ((date, error) in dates) assertEquals("The date «$date»", error, said { paste(dialog, DATE, date) })
        assertTrue("Nothing is written", coin.swaps.isEmpty())
        paste(dialog, DATE, "20-05-2026")
        save(dialog)
        assertEquals(listOf(0.1, 2.0, 6_800.0), coin.swaps.single().let { (purchase, sale) ->
            listOf(sale.soldQuantity(), purchase.quantity, sale.proceeds)
        })
    }

    /**
     * The price of the coin received is looked up for the day of the swap, once the coin is chosen: while it is asked
     * for the line says so; when it comes, it is filled in with the coins the value buys at it, and written with them.
     */
    @Test fun thePriceOfTheCoinReceivedIsLookedUpForTheDayAndGivesTheCoinsReceived() {
        coin.closes["ethereum 2026-05-20"] = 3_400.0
        val dialog = open()
        paste(dialog, DATE, "20-05-2026")
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        assertEquals("Ищем цену ETH на 20-05-2026…", priceNote(dialog))
        assertEquals("Nothing yet", listOf("", ""), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        coin.answerRates()
        settle()
        assertEquals("Asked for once", listOf("ethereum 2026-05-20"), coin.closesAsked)
        assertEquals("Цена ETH на 20-05-2026: закрытие дня по UTC. Её можно исправить.", priceNote(dialog))
        assertEquals("3400", fields(dialog)[PRICE].text)
        assertEquals("6000 at 3400, to a satoshi", "1.76470588", fields(dialog)[RECEIVED].text)
        paste(dialog, RECEIVED, "3")
        assertEquals("The coins typed: the deal's price", "2000", fields(dialog)[PRICE].text)
        paste(dialog, RECEIVED, "")
        assertEquals("No longer typed: the day's price again", "Ищем цену ETH на 20-05-2026…", priceNote(dialog))
        coin.answerRates()
        settle()
        assertEquals(listOf("3400", "1.76470588"), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        paste(dialog, VALUE, "6800")
        assertEquals("The coins follow the value", "2", fields(dialog)[RECEIVED].text)
        assertEquals("Not asked for again", 2, coin.closesAsked.size)
        save(dialog)
        val (purchase, sale) = coin.swaps.single()
        assertEquals(listOf("ethereum", 2.0, 3_400.0, "2026-05-20", 6_800.0), bought(purchase).drop(1))
        assertEquals(listOf(0.1, 6_800.0), listOf(sale.soldQuantity(), sale.proceeds))
    }

    /** The day's price that comes once the coins received are typed is not taken: the price stays the deal's. */
    @Test fun theDaysPriceComesTooLateOnceTheCoinsAreTyped() {
        coin.closes["ethereum 2026-05-20"] = 9_999.0
        val dialog = open()
        paste(dialog, DATE, "20-05-2026")
        paste(dialog, GIVEN, "0.1")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        paste(dialog, RECEIVED, "2")
        coin.answerRates()
        settle()
        assertEquals("6000 for 2", "3000", fields(dialog)[PRICE].text)
        assertEquals("Цена по сделке: стоимость, делённая на полученное количество.", priceNote(dialog))
    }

    /** Today's price is the quote the portfolio has of the coin received: nothing is looked up. */
    @Test fun todayThePriceIsTheQuoteThePortfolioHas() {
        coin.quotes["ethereum"] = 3_000.0
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        assertEquals("Текущая цена ETH. Её можно исправить.", priceNote(dialog))
        assertEquals(listOf("3000", "2"), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        coin.answerRates()
        assertTrue("Nothing is looked up", coin.closesAsked.isEmpty())
        paste(dialog, DATE, "20-05-2026")
        assertEquals("Another day's is", "Ищем цену ETH на 20-05-2026…", priceNote(dialog))
        assertEquals(listOf("", ""), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
    }

    /** A quote of nothing is no price: the day's close is looked up, yesterday's for today. */
    @Test fun aQuoteOfNothingIsNotThePrice() {
        coin.quotes["ethereum"] = 0.0
        val dialog = open()
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        assertEquals("Ищем цену ETH на $TODAY…", priceNote(dialog))
        assertEquals("", fields(dialog)[PRICE].text)
    }

    /**
     * Of the price and the coins received, the one typed last stays and the other is worked out from it and the
     * value; with neither typed the price follows the day again. A price no source has is said, and can be typed.
     */
    @Test fun aPriceTypedGivesTheCoinsAndTheCoinsTypedGiveThePrice() {
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        coin.answerRates()
        settle()
        assertEquals("Не удалось узнать цену ETH на $TODAY. Укажите цену или количество сами.", priceNote(dialog))
        tap(dialog, PRICE)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "2000")
        assertEquals("Цена введена вручную: количество считается по ней.", priceNote(dialog))
        assertEquals("6000 at 2000", "3", fields(dialog)[RECEIVED].text)
        assertEquals("The cursor stays in the price", "2000" to 4, field(dialog, PRICE))
        paste(dialog, PRICE, "")
        assertEquals("No longer typed: the day's price again", "Ищем цену ETH на $TODAY…", priceNote(dialog))
        coin.answerRates()
        settle()
        assertEquals("Asked for again", 2, coin.closesAsked.size)
        paste(dialog, PRICE, "2000")
        tap(dialog, RECEIVED)
        paste(dialog, RECEIVED, "4")
        assertEquals("Цена по сделке: стоимость, делённая на полученное количество.", priceNote(dialog))
        assertEquals("6000 for 4", "1500", fields(dialog)[PRICE].text)
        paste(dialog, VALUE, "7000")
        assertEquals("The coins typed stay", "4", fields(dialog)[RECEIVED].text)
        assertEquals("7000 for 4", "1750", fields(dialog)[PRICE].text)
        paste(dialog, PRICE, "1000")
        assertEquals("The price typed last: the coins follow", "7", fields(dialog)[RECEIVED].text)
        paste(dialog, PRICE, "")
        assertEquals("Neither typed: the day's price is asked for again", "Ищем цену ETH на $TODAY…", priceNote(dialog))
        assertEquals("", fields(dialog)[RECEIVED].text)
        coin.answerRates()
        assertEquals(3, coin.closesAsked.size)
        paste(dialog, PRICE, "1000")
        paste(dialog, RECEIVED, "5")
        assertEquals("The coins typed last: the price follows", "1400", fields(dialog)[PRICE].text)
        paste(dialog, RECEIVED, "")
        assertEquals("Neither typed again", "Ищем цену ETH на $TODAY…", priceNote(dialog))
        assertEquals("The deal's price is not kept as one typed", "", fields(dialog)[PRICE].text)
        coin.answerRates()
        assertEquals(4, coin.closesAsked.size)
    }

    /**
     * The price follows the date typed: an answer for the day typed before comes too late, and a date half typed
     * has none.
     */
    @Test fun thePriceFollowsTheDateTyped() {
        coin.closes["ethereum 2026-05-20"] = 3_400.0
        coin.closes["ethereum 2026-05-21"] = 3_000.0
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        paste(dialog, DATE, "20-05-2026")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        paste(dialog, DATE, "20-05-20")
        coin.answerRates()
        settle()
        assertEquals("The answer for a date since half erased", "", fields(dialog)[PRICE].text)
        assertEquals("Цена подставится, когда будет указана дата обмена.", priceNote(dialog))
        coin.closesAsked.clear()
        paste(dialog, DATE, "20-05-2026")
        paste(dialog, DATE, "21-05-2026")
        coin.answerRates()
        settle()
        assertEquals(listOf("ethereum 2026-05-20", "ethereum 2026-05-21"), coin.closesAsked)
        assertEquals("Цена ETH на 21-05-2026: закрытие дня по UTC. Её можно исправить.", priceNote(dialog))
        assertEquals(listOf("3000", "2"), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        paste(dialog, DATE, "21-05-20")
        assertEquals("Цена подставится, когда будет указана дата обмена.", priceNote(dialog))
        assertEquals(listOf("", ""), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        paste(dialog, DATE, "20-05-2026")
        coin.answerRates()
        settle()
        assertEquals(listOf("3400", "1.76470588"), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
    }

    /** The answer for a day typed before, when it comes after the answer for the day typed since, is not taken. */
    @Test fun anAnswerThatComesAfterALaterOnesIsNotTaken() {
        coin.closes["ethereum 2026-05-21"] = 3_000.0
        val usual = AppContainer.of(activity).dayPrices
        val slow = StandardTestDispatcher()
        AppContainer.of(activity).replaceDayPrices(DayPriceSearch({ _, day -> DayPrice(9_999.0, day) }, slow))
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        paste(dialog, DATE, "20-05-2026")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        AppContainer.of(activity).replaceDayPrices(usual)
        paste(dialog, DATE, "21-05-2026")
        coin.answerRates()
        settle()
        assertEquals(listOf("3000", "2"), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        slow.scheduler.runCurrent()
        settle()
        assertEquals("Too late", listOf("3000", "2"), listOf(PRICE, RECEIVED).map { fields(dialog)[it].text })
        assertEquals("Цена ETH на 21-05-2026: закрытие дня по UTC. Её можно исправить.", priceNote(dialog))
    }

    /**
     * The form lets the keyboard open (a dialog without a text field in its view at first keeps it away from its
     * window: AlertController), fills the screen, and the keyboard shrinks it rather than covering the fields.
     */
    @Test fun theKeyboardCanOpenAndShrinksTheForm() {
        val window = open().window!!
        val flags = window.attributes.flags
        assertEquals("Window flags", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
        val resize = window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, resize)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.height)
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(
        UiDialogs.negative(dialog),
        UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog),
    ).map { button -> button.text.takeIf { button.shown } }

    /** The form offers «Отмена» and «Сохранить», and nothing more; in English «Cancel» and «Save». */
    @Test fun theFormOffersCancelAndSave() {
        assertEquals(listOf("Отмена", "Сохранить", null), buttons(open()))
        coin.dismissAll()
        AppLanguage.use(true)
        assertEquals(listOf("Cancel", "Save", null), buttons(open()))
    }

    /** «Отмена» closes the form, what was typed in it written nowhere. */
    @Test fun cancelClosesTheFormAndWritesNothing() {
        val dialog = open()
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        choose(dialog, "Выбрать монету, которую получаете", "ethereum")
        assertTrue(UiDialogs.negative(dialog).press())
        settle()
        assertFalse("«Отмена» closes the form", dialog.isShowing)
        assertTrue("Nothing is written", coin.swaps.isEmpty())
    }

    @Test fun theFormIsDrawnByCompose() {
        assertEquals("KitDialog", open().javaClass.simpleName)
    }

    @Test fun inEnglishTheFormSaysSoToo() {
        AppLanguage.use(true)
        val dialog = open()
        assertEquals("Swap BTC", UiDialogs.title(dialog))
        val labels = listOf(
            "You give BTC", "Date, DD-MM-YYYY", "Given, BTC", "Choose the coin you receive",
            "Price of the coin received, USD", "Coins received", "Trade value, USD",
        )
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertEquals("Save", UiDialogs.positive(dialog).text)
        assertEquals("Enter the quantities and the trade value.", preview(dialog))
        save(dialog)
        assertEquals("Choose the coin you receive.", error(dialog))
        choose(dialog, "Choose the coin you receive", "ethereum")
        assertTrue(texts(dialog).toString(), texts(dialog).contains("You receive: ETH"))
        assertEquals("The coin received in the hint", "Received, ETH", fields(dialog)[RECEIVED].hint)
        tap(dialog, GIVEN)
        press(dialog, "0.1")
        assertEquals(
            "Balance BTC: 0.5 → 0.4\nProfit on BTC in the swap: +$2,000.00\nCost basis ETH: $6,000.00",
            preview(dialog),
        )
        assertEquals("Looking up the ETH price for $TODAY…", priceNote(dialog))
        save(dialog)
        assertEquals(
            "Enter how much ETH was received, or the price of ETH: the quantity is then worked out.",
            error(dialog),
        )
        coin.answerRates()
        settle()
        assertEquals(
            "Could not find the ETH price for $TODAY. Enter the price or the quantity yourself.",
            priceNote(dialog),
        )
        tap(dialog, RECEIVED)
        press(dialog, "2")
        assertEquals("The price of the deal: its value divided by the quantity received.", priceNote(dialog))
        save(dialog)
        assertEquals("What is written is not translated", "на ETH", coin.swaps.single().second.note)
    }

    private companion object {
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
