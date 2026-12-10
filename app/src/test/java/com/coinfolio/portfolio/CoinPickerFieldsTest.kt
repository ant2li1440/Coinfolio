package com.coinfolio.portfolio

import android.app.AlertDialog
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import java.time.Duration
import java.util.function.BooleanSupplier
import java.util.function.Consumer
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
import org.robolectric.shadows.ShadowAlertDialog

/**
 * The text fields of «Добавить монету» (CoinPicker.search) and «Данные монеты» (CoinPicker.confirm), as the app shows
 * them (AccountDialogs) on a phone in a hand (touch mode).
 *
 * «Добавить монету»: «Название или тикер монеты» over its field, a keyboard of plain text. «Найти» with nothing typed
 * says what to type and searches nothing; a search says it is searching, then lists the coins found, or says that none
 * were found or why it failed. A coin found opens «Данные монеты» filled in.
 *
 * «Данные монеты»: «ID CoinGecko» (plain text, no suggestions), «Название монеты» (plain text) and «Тикер» (capitals).
 * «Добавить» adds the coin, its id in small letters and its ticker in capitals, or says what is wrong.
 *
 * A tap on a field gives it the cursor after its text; delete at the very start deletes what is after it, as
 * NumberField has it. In English the dialogs say so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class CoinPickerFieldsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** The open account, as the app keeps it. */
    private val account = AccountSession(activity) { null }

    /** Each coin «Добавить» added, and each coin passed on to what opened the dialogs. */
    private val saved = mutableListOf<Portfolio.Asset>()
    private val picked = mutableListOf<Portfolio.Asset>()

    private val picker = CoinPicker(activity, kit, object : CoinPicker.Host {
        override fun session() = BooleanSupplier { true }
        override fun sessionScope() = account.scope()
        override fun canSave() = true
        override fun assets() = listOf(Portfolio.asset("bitcoin"), Portfolio.asset("ethereum"))
        override fun customAssets() = LinkedHashMap<String, Portfolio.Asset>()
        override fun save(asset: Portfolio.Asset, answered: Consumer<String?>) {
            saved += asset
        }
        override fun dialog(): AlertDialog.Builder = dialogs.builder()
        override fun show(dialog: AlertDialog) = dialogs.show(dialog)
        override fun render() = Unit
    })

    /** Each term CoinGecko was asked for, and what it answers: the coins found, or the reason it failed. */
    private val asked = mutableListOf<String>()
    private var found: List<Portfolio.Asset> = listOf(SOLANA)
    private var failure: String? = null

    /** Where CoinGecko is asked: the search waits there until the test lets it answer. */
    private val coinGecko = StandardTestDispatcher()

    /**
     * Something drawn by Compose on screen from the start. «Добавить монету» on Views has nothing drawn by Compose, and
     * waitForIdle then waits two seconds each time for something drawn by Compose to appear.
     */
    private fun composeOnScreen() {
        activity.setContentView(ComposeView(activity).apply { setContent {} })
    }

    @Before fun russian() {
        composeOnScreen()
        I18n.use(false)
        AppContainer.of(activity).replaceCoinSearch(
            CoinSearch({ term ->
                asked += term
                failure?.let { throw IOException(it) }
                found
            }, coinGecko),
        )
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * The dialog [show] opened, on a phone in a hand (touch mode), its window drawn after each layout as on a device
     * ([WindowFrames]); returned once shown.
     */
    private fun opened(show: () -> Unit): AlertDialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        show()
        WindowFrames.drawAfterLayout(ShadowAlertDialog.getLatestAlertDialog().window!!)
        settle()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    /** «Добавить монету», opened. */
    private fun search(): AlertDialog = opened { picker.search { picked += it } }

    /** «Данные монеты» for [proposed] (null: a coin typed by hand), opened. */
    private fun confirm(proposed: Portfolio.Asset?): AlertDialog = opened { picker.confirm(proposed) { picked += it } }

    /** The dialog's text fields, as many as [count]. */
    private fun fields(dialog: AlertDialog, count: Int): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", count, it.size) }

    private fun keyboard(dialog: AlertDialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: AlertDialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /**
     * A finger's tap on the dialog's field [at] of [count], just inside its text's start (in the first character, where
     * a field that kept the finger's place would put the cursor before the end).
     */
    private fun tap(dialog: AlertDialog, at: Int, count: Int) {
        val root = dialog.window!!.decorView
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val bounds = fields(dialog, count)[at].bounds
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

    /**
     * Types [keys] at the cursor one key at a time, as the system's keyboard types them, the dialog drawn after each.
     */
    private fun press(dialog: AlertDialog, keys: String) {
        for (key in keys) {
            assertTrue("A field has the cursor for «$key»", UiFields.press(dialog.window!!.decorView, key.toString()))
            settle()
        }
    }

    /** «Найти» of «Добавить монету», in the language shown. */
    private fun findButton(dialog: AlertDialog): UiNodes.Node {
        val find = I18n.tr("Найти") ?: "Найти"
        return UiNodes.find(dialog.window!!.decorView, find) ?: throw AssertionError("«$find» is in the dialog")
    }

    /** «Найти» tapped. */
    private fun find(dialog: AlertDialog) {
        assertTrue("«Найти» handled the tap", findButton(dialog).click())
        settle()
    }

    /** CoinGecko answers the searches made so far, and the dialog hears it. */
    private fun answer() {
        coinGecko.scheduler.runCurrent()
        settle()
    }

    /** «Добавить» of «Данные монеты» tapped. */
    private fun add(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
    }

    @Test fun aCoinIsSearchedForByItsNameOrTicker() {
        val dialog = search()
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Название или тикер монеты"))
        assertEquals("The field is empty", listOf(""), fields(dialog, 1).map { it.text })
        tap(dialog, 0, 1)
        assertEquals("A keyboard of plain text", InputType.TYPE_CLASS_TEXT, keyboard(dialog))
        press(dialog, "sol")
        find(dialog)
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Ищем монеты…"))
        assertFalse("One search at a time", findButton(dialog).enabled)
        answer()
        assertEquals("CoinGecko is asked for what is typed", listOf("sol"), asked)
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Solana · SOL\nID: solana"))
        assertFalse(texts(dialog).contains("Ищем монеты…"))
        assertTrue("Another search can start", findButton(dialog).enabled)
    }

    @Test fun nothingTypedSaysWhatToTypeAndSearchesNothing() {
        val dialog = search()
        find(dialog)
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Введите название или тикер."))
        tap(dialog, 0, 1)
        press(dialog, "   ")
        find(dialog)
        assertTrue("Spaces are nothing", asked.isEmpty())
        assertTrue(texts(dialog).contains("Введите название или тикер."))
    }

    @Test fun aSearchThatFindsNothingOrFailsSaysSo() {
        val dialog = search()
        tap(dialog, 0, 1)
        press(dialog, "zzz")
        found = emptyList()
        find(dialog)
        answer()
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Монеты не найдены"))
        failure = "Нет связи с CoinGecko"
        find(dialog)
        answer()
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Нет связи с CoinGecko"))
        assertTrue("Another search can start", findButton(dialog).enabled)
    }

    @Test fun aCoinFoundOpensItsDataFilledIn() {
        val search = search()
        tap(search, 0, 1)
        press(search, "sol")
        find(search)
        answer()
        val row = UiNodes.find(search.window!!.decorView, "Выбрать Solana, SOL, ID solana")
        assertTrue("The coin found can be chosen", row != null && row.click())
        val form = ShadowAlertDialog.getLatestAlertDialog()
        WindowFrames.drawAfterLayout(form.window!!)
        settle()
        assertFalse("«Добавить монету» closes", search.isShowing)
        assertEquals("Данные монеты", shadowOf(form).title.toString())
        assertEquals(listOf("solana", "Solana", "SOL"), fields(form, 3).map { it.text })
        assertTrue(texts(form).toString(), texts(form).contains("Solana · SOL"))
        add(form)
        assertEquals(listOf(SOLANA.id), saved.map { it.id })
        assertEquals(listOf(SOLANA.id), picked.map { it.id })
    }

    /** Each field of «Данные монеты» asks for the keyboard its EditText asked for. */
    @Test fun eachFieldOfTheCoinsDataAsksForItsKeyboard() {
        val form = confirm(null)
        assertTrue(texts(form).toString(), texts(form).containsAll(listOf("ID CoinGecko", "Название монеты", "Тикер")))
        assertEquals("Empty", listOf("", "", ""), fields(form, 3).map { it.text })
        val text = InputType.TYPE_CLASS_TEXT
        val keyboards = listOf(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, text,
            text or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        for ((at, expected) in keyboards.withIndex()) {
            tap(form, at, 3)
            assertEquals("The keyboard of field $at", expected, keyboard(form))
        }
    }

    @Test fun aCoinTypedByHandIsAddedWithItsIdInSmallLettersAndItsTickerInCapitals() {
        val form = confirm(null)
        tap(form, ID, 3)
        press(form, "My-Coin")
        tap(form, NAME, 3)
        press(form, "Моя монета")
        tap(form, TICKER, 3)
        press(form, "my")
        assertEquals(listOf("My-Coin", "Моя монета", "my"), fields(form, 3).map { it.text })
        add(form)
        assertFalse("The form closes", form.isShowing)
        assertEquals(listOf("my-coin", "MY", "Моя монета"), saved.single().let { listOf(it.id, it.symbol, it.name) })
    }

    @Test fun whatIsWrongIsSaidAndNothingIsAdded() {
        val form = confirm(null)
        add(form)
        assertTrue(texts(form).toString(), texts(form).contains("Укажите корректный идентификатор CoinGecko."))
        assertTrue("The form stays open", form.isShowing)
        assertTrue("Nothing is added", saved.isEmpty())
    }

    @Test fun aTapGivesAFieldTheCursorAfterItsText() {
        val form = confirm(SOLANA)
        for ((at, text) in listOf("solana", "Solana", "SOL").withIndex()) {
            tap(form, at, 3)
            val cursors = fields(form, 3).map { it.cursor }
            val expected = List(3) { if (it == at) text.length else null }
            assertEquals("Field $at has the cursor after its text", expected, cursors)
        }
        val search = search()
        tap(search, 0, 1)
        press(search, "sol")
        assertEquals(listOf(3), fields(search, 1).map { it.cursor })
    }

    /**
     * Delete with the cursor at the very start of a field deletes what is after it, however the keyboard deletes (as
     * NumberField has it), and «Добавить» adds what is left.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val form = confirm(Portfolio.Asset("xsolana", "SOL", "Solana", "◈"))
        val root = form.window!!.decorView
        tap(form, ID, 3)
        fields(form, 3)[ID].place(0)
        settle()
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("solana", "olana", "lana"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start", left, fields(form, 3)[ID].text)
            assertEquals("$how at the start keeps the cursor there", 0, fields(form, 3)[ID].cursor)
        }
        add(form)
        assertEquals(listOf("lana"), saved.map { it.id })
    }

    /**
     * Both dialogs let the keyboard open: a dialog without a text field in its view at first keeps it away from its
     * window (AlertController).
     */
    @Test fun theKeyboardCanOpen() {
        for (open in listOf(::search) + { confirm(null) }) {
            val flags = open().window!!.attributes.flags
            assertEquals("Window flags", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
            dialogs.dismissAll()
        }
    }

    @Test fun inEnglishTheDialogsSaySoToo() {
        I18n.use(true)
        val search = search()
        assertEquals("Add a coin", shadowOf(search).title.toString())
        assertTrue(texts(search).toString(), texts(search).contains("Coin name or ticker"))
        find(search)
        assertTrue(texts(search).toString(), texts(search).contains("Enter a name or ticker."))
        tap(search, 0, 1)
        press(search, "zzz")
        found = emptyList()
        find(search)
        assertTrue(texts(search).toString(), texts(search).contains("Searching coins…"))
        answer()
        assertTrue(texts(search).toString(), texts(search).contains("No coins found"))
        val form = confirm(null)
        assertEquals("Coin details", shadowOf(form).title.toString())
        assertTrue(texts(form).toString(), texts(form).containsAll(listOf("CoinGecko ID", "Coin name", "Ticker")))
        assertEquals("Add", form.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
    }

    private companion object {
        val SOLANA = Portfolio.asset("solana")!!

        const val ID = 0
        const val NAME = 1
        const val TICKER = 2

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
