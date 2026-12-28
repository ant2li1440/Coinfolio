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
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.time.Duration
import java.util.function.BooleanSupplier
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
 * The form of an asset other than coins, «Другой актив» for a new one and «Изменить актив» for one saved
 * (OtherAssetsScreen.showEditor), as the app shows it (full screen, shrunk by the keyboard) on a phone in a hand
 * (touch mode). Its fields, «Название (например, «Вклад в банке»)» and «Стоимость», do not have the cursor as it
 * opens; a tap gives a field the cursor after what is in it. The name asks for a keyboard of plain text, the value for
 * one of digits with a decimal point, and of what the keyboard types the value keeps the digits and one point only.
 * Delete with the cursor at the very start deletes what is after it. «Сохранить» saves the asset as typed, in the
 * currency chosen, a saved one under its own id; or it says what is wrong and saves nothing. In English the form says
 * so too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class OtherAssetFormTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    /** Each asset «Сохранить» saved. */
    private val saved = mutableListOf<Portfolio.OtherAsset>()

    /** The id of each asset «Удалить» deleted. */
    private val deleted = mutableListOf<String>()

    private val screen = OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun otherAssets() = listOf(SAFE)
        override fun snapshot(): PortfolioAnalytics.Snapshot? = null
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun openOperations(coin: String) = Unit
        override fun openOtherAssets() = Unit
        override fun render() = Unit
        override fun canEdit() = true
        override fun session() = BooleanSupplier { true }
        override fun save(asset: Portfolio.OtherAsset) {
            saved += asset
        }

        override fun delete(id: String) {
            deleted += id
        }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
    })

    @Before fun russian() {
        AppLanguage.use(false)
        Formats.currency = "USD"
    }

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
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
     * Opens the form for [existing] (null: a new asset) on a phone in a hand (touch mode), its window drawn after each
     * layout as on a device ([WindowFrames]); returns it once shown.
     */
    private fun open(existing: Portfolio.OtherAsset?): Dialog {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        screen.showEditor(existing)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        return ShadowDialog.getLatestDialog()
    }

    /** The form's two text fields: the name ([NAME]), then the value ([VALUE]). */
    private fun fields(dialog: Dialog): List<UiFields.Field> =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 2, it.size) }

    private fun keyboard(dialog: Dialog): Int? = UiFields.keyboard(dialog.window!!.decorView)

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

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

    /** The labels of the form's buttons: «Отмена», «Сохранить», then the third one, or null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

    /** Taps «Сохранить». */
    private fun save(dialog: Dialog) {
        UiDialogs.positive(dialog).press()
        settle()
    }

    @Test fun aNewAssetIsTypedAndSavedInTheChosenCurrency() {
        val dialog = open(null)
        assertEquals("Другой актив", UiDialogs.title(dialog))
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(listOf(NAME_LABEL, "Стоимость")))
        assertEquals(listOf("", ""), fields(dialog).map { it.text })
        assertEquals("No cursor in a field as the form opens", listOf(null, null), fields(dialog).map { it.cursor })
        tap(dialog, NAME)
        assertEquals("A tap gives the name the cursor", 0, fields(dialog)[NAME].cursor)
        assertEquals("A keyboard for plain text", InputType.TYPE_CLASS_TEXT, keyboard(dialog))
        press(dialog, "Вклад")
        tap(dialog, VALUE)
        assertEquals("A tap gives the value the cursor", 0, fields(dialog)[VALUE].cursor)
        assertEquals("A keyboard of digits with a decimal point", NUMBER_KEYBOARD, keyboard(dialog))
        press(dialog, "1500.75")
        assertEquals(listOf("Вклад", "1500.75"), fields(dialog).map { it.text })
        assertTrue(UiNodes.find(dialog.window!!.decorView, "Валюта: EUR")!!.click())
        settle()
        save(dialog)
        val asset = saved.single()
        assertTrue("A new id: ${asset.id}", asset.id.matches(NEW_ID))
        assertEquals(listOf<Any>("Вклад", 1500.75, "EUR"), listOf(asset.name, asset.value, asset.currency))
        assertFalse("The form closes", dialog.isShowing)
    }

    @Test fun aSavedAssetShowsWhatItHoldsAndIsSavedUnderItsId() {
        val dialog = open(SAFE)
        assertEquals("Изменить актив", UiDialogs.title(dialog))
        assertEquals(listOf("Сейф", "500.0"), fields(dialog).map { it.text })
        assertEquals("No cursor in a field as the form opens", listOf(null, null), fields(dialog).map { it.cursor })
        val chosen = UiNodes.all(dialog.window!!.decorView).map { it.description }.filter { it.startsWith("Валюта: ") }
        assertEquals(listOf("Валюта: USD", "Валюта: RUB, выбрано", "Валюта: EUR"), chosen)
        tap(dialog, NAME)
        assertEquals("A tap puts the cursor after the name", "Сейф".length, fields(dialog)[NAME].cursor)
        press(dialog, " дома")
        tap(dialog, VALUE)
        assertEquals("A tap puts the cursor after the value", "500.0".length, fields(dialog)[VALUE].cursor)
        press(dialog, "5")
        save(dialog)
        val asset = saved.single()
        val kept = listOf(asset.id, asset.name, asset.value, asset.currency)
        assertEquals("Under its id, as typed, in its currency", listOf<Any>("safe", "Сейф дома", 500.05, "RUB"), kept)
    }

    /**
     * The value takes from the keyboard what a number is typed with: digits, and one decimal point, typed as a comma
     * too. A letter, a space, a minus or a second mark is not typed at all.
     */
    @Test fun theValueKeepsTheDigitsAndOnePointOfWhatIsTyped() {
        val dialog = open(null)
        tap(dialog, VALUE)
        press(dialog, "1 5a00-,7.,5")
        assertEquals("1500.75", fields(dialog)[VALUE].text)
        assertEquals("The cursor after what was kept", "1500.75".length, fields(dialog)[VALUE].cursor)
        press(dialog, "x")
        assertEquals("1500.75", fields(dialog)[VALUE].text)
    }

    /**
     * A key pressed with the cursor inside the value: a digit goes in there, the cursor after it; what the value does
     * not take (a letter, a second point, also just before or after the point or at the end) changes nothing, the
     * cursor staying where it was. A piece put in at once, as pasted, keeps its digits and, where the rest of the value
     * has no point, the last of its points.
     */
    @Test fun inTheMiddleAndPastedTheValueKeepsWhatItTakes() {
        val dialog = open(SAFE)
        tap(dialog, VALUE)
        fields(dialog)[VALUE].place(1)
        settle()
        for ((key, kept) in listOf("a" to ("500.0" to 1), "9" to ("5900.0" to 2), "." to ("5900.0" to 2))) {
            press(dialog, key)
            assertEquals("«$key» pressed", kept, fields(dialog)[VALUE].let { it.text to it.cursor })
        }
        for (at in listOf(4, 5, 6)) {
            fields(dialog)[VALUE].place(at)
            settle()
            press(dialog, ".")
            assertEquals("A second point at $at", "5900.0" to at, fields(dialog)[VALUE].let { it.text to it.cursor })
        }
        // Put in at once with the cursor at the end: all of the value replaced, not a piece added after it.
        fields(dialog)[VALUE].type("1.2.3x4")
        settle()
        assertEquals("12.34" to 5, fields(dialog)[VALUE].let { it.text to it.cursor })
        save(dialog)
        assertEquals(12.34, saved.single().value, 0.0)
    }

    /**
     * Delete with the cursor at the very start of either field deletes what is after it, however the keyboard
     * deletes (as NumberField has it), and the form saves what is left.
     */
    @Test fun deleteAtTheStartDeletesWhatIsAfterIt() {
        val dialog = open(SAFE)
        val root = dialog.window!!.decorView
        tap(dialog, VALUE)
        fields(dialog)[VALUE].place(0)
        settle()
        val ways = listOf(UiFields.Deleting.TEXT, UiFields.Deleting.KEY, UiFields.Deleting.HARD_KEY)
        for ((how, left) in ways.zip(listOf("00.0", "0.0", ".0"))) {
            assertTrue("$how at the start: a field has the cursor", UiFields.delete(root, how))
            settle()
            assertEquals("$how at the start", left, fields(dialog)[VALUE].text)
            assertEquals("$how at the start keeps the cursor there", 0, fields(dialog)[VALUE].cursor)
        }
        tap(dialog, NAME)
        fields(dialog)[NAME].place(0)
        settle()
        assertTrue(UiFields.delete(root, UiFields.Deleting.TEXT))
        settle()
        assertEquals("ейф", fields(dialog)[NAME].text)
        save(dialog)
        assertEquals(listOf<Any>("ейф", 0.0), saved.single().let { listOf(it.name, it.value) })
    }

    /** What is wrong is said under the fields, the form stays open, and nothing is saved until it is put right. */
    @Test fun aMissingValueOrNameIsSaidAndNothingIsSaved() {
        val dialog = open(null)
        save(dialog)
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Укажите стоимость числом."))
        tap(dialog, VALUE)
        press(dialog, ".")
        save(dialog)
        assertTrue("A point alone is no number", texts(dialog).contains("Укажите стоимость числом."))
        press(dialog, "5")
        save(dialog)
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Название должно содержать от 1 до 100 символов."))
        assertTrue("The form stays open", dialog.isShowing)
        assertTrue("Nothing is saved", saved.isEmpty())
        tap(dialog, NAME)
        press(dialog, "Вклад")
        save(dialog)
        assertEquals(listOf<Any>("Вклад", 0.5), saved.single().let { listOf(it.name, it.value) })
    }

    /**
     * The form lets the keyboard open (a dialog without a text field in its view at first keeps it away from its
     * window: AlertController), fills the screen, and the keyboard shrinks it rather than covering the fields.
     */
    @Test fun theKeyboardCanOpenAndShrinksTheForm() {
        for (existing in listOf(null, SAFE)) {
            val window = open(existing).window!!
            val flags = window.attributes.flags
            assertEquals("Window flags for $existing", 0, flags and (FLAG_ALT_FOCUSABLE_IM or FLAG_NOT_FOCUSABLE))
            val resize = window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, resize)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.width)
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, window.attributes.height)
            dialogs.dismissAll()
        }
    }

    /** A new asset's form offers «Отмена» and «Сохранить»; a saved one's «Удалить» too, and nothing more. */
    @Test fun theFormOffersCancelSaveAndForASavedAssetDelete() {
        val added = open(null)
        assertEquals(listOf("Отмена", "Сохранить", null), buttons(added))
        dialogs.dismissAll()
        assertEquals("Изменить актив", UiDialogs.title(open(SAFE)))
        assertEquals(listOf("Отмена", "Сохранить", "Удалить"), buttons(ShadowDialog.getLatestDialog()))
    }

    @Test fun theFormIsDrawnByCompose() {
        assertEquals("KitDialog", open(null).javaClass.simpleName)
    }

    /** «Отмена» closes the form and saves nothing; «Удалить» closes it and deletes the asset. */
    @Test fun cancelSavesNothingAndDeleteDeletesTheAsset() {
        val cancelled = open(SAFE)
        tap(cancelled, NAME)
        press(cancelled, "1")
        assertTrue(UiDialogs.negative(cancelled).press())
        settle()
        assertFalse(cancelled.isShowing)
        assertTrue("Nothing is saved", saved.isEmpty())
        assertTrue("Nothing is deleted", deleted.isEmpty())

        val form = open(SAFE)
        assertTrue(UiDialogs.neutral(form).press())
        settle()
        assertFalse(form.isShowing)
        assertEquals(listOf(SAFE.id), deleted)
        assertTrue("Nothing is saved", saved.isEmpty())
    }

    @Test fun inEnglishTheFormSaysSoToo() {
        AppLanguage.use(true)
        val dialog = open(null)
        assertEquals("Other asset", UiDialogs.title(dialog))
        val labels = listOf("Name (for example, “Bank deposit”)", "Value")
        assertTrue(texts(dialog).toString(), texts(dialog).containsAll(labels))
        assertEquals("Save", UiDialogs.positive(dialog).text)
        save(dialog)
        assertTrue(texts(dialog).toString(), texts(dialog).contains("Enter the value as a number."))
        tap(dialog, NAME)
        press(dialog, "Deposit")
        tap(dialog, VALUE)
        press(dialog, "2.5")
        save(dialog)
        assertEquals(listOf<Any>("Deposit", 2.5), saved.single().let { listOf(it.name, it.value) })
    }

    private companion object {
        val SAFE = Portfolio.OtherAsset("safe", "Сейф", 500.0, "RUB")

        const val NAME = 0
        const val VALUE = 1
        const val NAME_LABEL = "Название (например, «Вклад в банке»)"

        /** Digits with a decimal point. */
        const val NUMBER_KEYBOARD = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        /** A random UUID, as a new asset's id is. */
        val NEW_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

        /** Where a field's text starts: 12dp in from the field's left edge (KitFieldFit.FORM). */
        const val TEXT_START_DP = 12

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
