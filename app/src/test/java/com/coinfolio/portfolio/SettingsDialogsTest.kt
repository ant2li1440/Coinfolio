package com.coinfolio.portfolio

import android.app.Dialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Switch
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** «Внешний вид», «Уведомления» and «О приложении» show their choices and pass changes on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val model = SettingsViewModel(SettingsRepository(activity))

    /** Shows a dialog as the app does (PageGraph): translated, styled, and with what Compose needs in a dialog. */
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val calls = mutableListOf<String>()
    private val dialogs = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = model
        override fun question(): KitDialog.Builder = shower.question()
        override fun show(dialog: Dialog) = shower.show(dialog)
        override fun render() { calls += "render" }
        override fun recreate() { calls += "recreate" }
        override fun requestNotifications() { calls += "permission" }
        override fun setAppearance(mode: String) { calls += "theme $mode" }
        override fun setDisplayCurrency(code: String) {
            calls += "currency $code"
            model.setCurrency(code) // as DisplayCurrency does
        }
        override fun formatChanged() { calls += "format" }
        override fun versionName() = "9.9.9"
    })
    private val rounded = Formats.rounded
    private val currency = Formats.currency

    @Before fun russian() = I18n.use(false)

    @After fun restore() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        Formats.rounded = rounded
        Formats.currency = currency
        I18n.use(false)
    }

    /** The controls under [root] once Compose has shown its last change: it shows one on its next frame. */
    private fun drawn(root: View): List<UiNodes.Node> {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return UiNodes.all(root)
    }

    /** The button described as [description] in [root], as [drawn] finds it. */
    private fun button(root: View, description: String) = drawn(root).firstOrNull { it.description == description }

    private fun latest(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    private fun <T : View> find(v: View, type: Class<T>, out: MutableList<T> = mutableListOf()): List<T> {
        if (type.isInstance(v)) out += type.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), type, out)
        return out
    }

    /** What the switches of [dialog] say. */
    private fun switches(dialog: Dialog) =
        find(dialog.window!!.decorView, Switch::class.java).map { it.text.toString() }

    /** The dialog shown last (a message or a form, drawn by Compose or not), once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says: its title, its message and its one button; a message offers nothing to go back with. */
    private fun said(dialog: Dialog): List<String?> {
        assertFalse("No «Отмена»", UiDialogs.negative(dialog).shown)
        return listOf(UiDialogs.title(dialog), UiDialogs.message(dialog), UiDialogs.positive(dialog).text)
    }

    @Test fun aboutSaysWhatTheAppIsWithItsVersionAndCloses() {
        dialogs.showAbout()
        val about = shown()

        assertEquals(listOf("Coinfolio", ABOUT, "Закрыть"), said(about))
        UiDialogs.positive(about).press()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(about.isShowing)
    }

    @Test fun aboutIsDrawnByCompose() {
        dialogs.showAbout()

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    @Test fun aboutIsSaidInEnglish() {
        I18n.use(true)
        dialogs.showAbout()

        val about = "Coinfolio 3.2 — Vogue Edition\nVersion 9.9.9\n\nA personal portfolio of crypto and other " +
            "assets. Data stays in your account; exchange keys stay on this phone.\n\nFinance meets Art."
        assertEquals(listOf("Coinfolio", about, "Close"), said(shown()))
    }

    /** The labels of [dialog]'s buttons in their places: negative, positive, neutral; null where none is. */
    private fun buttons(dialog: Dialog): List<String?> = listOf(UiDialogs.negative(dialog), UiDialogs.positive(dialog),
        UiDialogs.neutral(dialog)).map { button -> button.text.takeIf { button.shown } }

    /** «Внешний вид» offers «Закрыть» and nothing more; it closes the dialog and changes nothing. */
    @Test fun appearanceClosesWithCloseAndChangesNothing() {
        dialogs.showAppearance()
        val appearance = shown()
        assertEquals("Внешний вид", UiDialogs.title(appearance))
        assertEquals(listOf("Закрыть", null, null), buttons(appearance))
        assertTrue(UiDialogs.negative(appearance).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("«Закрыть» closes the dialog", appearance.isShowing)
        assertEquals("Nothing is changed", emptyList<String>(), calls)
    }

    @Test fun appearanceIsDrawnByCompose() {
        dialogs.showAppearance()

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    @Test fun appearanceIsSaidInEnglish() {
        I18n.use(true)
        dialogs.showAppearance()
        val appearance = shown()
        assertEquals("Appearance", UiDialogs.title(appearance))
        assertEquals("Close", UiDialogs.negative(appearance).text)
        val said = switches(appearance)
        assertTrue(said.toString(), said.containsAll(listOf("Interface animation", "Round amounts")))
    }

    @Test fun roundingIsSavedAndAmountsAreFormattedAnew() {
        Formats.rounded = false
        dialogs.showAppearance()
        val rounding = find(latest().window!!.decorView, Switch::class.java).single { it.text == "Округлять суммы" }
        rounding.performClick()
        assertTrue(Formats.rounded)
        assertEquals(listOf("format"), calls)
    }

    @Test fun choosingAThemeClosesTheDialogAndAppliesIt() {
        dialogs.showAppearance()
        val dialog = latest()
        val dark = find(dialog.window!!.decorView, android.widget.RadioButton::class.java)
            .single { it.text == "Тёмная" }
        dark.performClick()
        assertEquals(listOf("theme dark"), calls)
        assertTrue(!dialog.isShowing)
    }

    /**
     * «Внешний вид» stays open after a currency is chosen: its row shows the new choice, and the currency
     * chosen before can be chosen again.
     */
    @Test fun aChosenCurrencyIsShownAndTheEarlierOneCanBeChosenAgain() {
        Formats.currency = "USD"
        dialogs.showAppearance()
        val root = latest().window!!.decorView
        fun chosen() = UiNodes.all(root).filter { it.description.startsWith("Валюта: ") && it.selected }
            .map { it.description }
        fun choose(code: String) {
            assertTrue(UiNodes.find(root, "Валюта: $code")!!.click())
            // Compose hears of the changed row on its next frame, which an earlier test of the run can leave
            // unanswered under Robolectric (see PerformanceChartTest.settle): the change is sent here.
            Snapshot.sendApplyNotifications()
            compose.waitForIdleIfShown()
        }
        assertEquals(listOf("Валюта: USD, выбрано"), chosen())
        choose("EUR")
        assertEquals(listOf("currency EUR"), calls)
        assertEquals(listOf("Валюта: EUR, выбрано"), chosen())
        choose("USD")
        assertEquals(listOf("currency EUR", "currency USD"), calls)
        assertEquals(listOf("Валюта: USD, выбрано"), chosen())
    }

    /** The whole of [view] is on screen, inside the dialogs around it. */
    private fun wholeOnScreen(view: View): Boolean {
        val shown = Rect()
        return view.getGlobalVisibleRect(shown) && shown.width() == view.width && shown.height() == view.height
    }

    /**
     * «Внешний вид» is taller than a phone's screen (Robolectric's is 320×470 dp): its end, the strength of
     * the artworks, can be brought into the dialog, and «Закрыть» stays on screen.
     */
    @Test fun theEndOfAppearanceCanBeScrolledIntoViewOnAPhone() {
        dialogs.showAppearance()
        val dialog = latest()
        compose.waitForIdleIfShown() // laid out
        val strength = find(dialog.window!!.decorView, SeekBar::class.java).single()
        assertTrue("The strength of the artworks is laid out", strength.height > 0)
        strength.requestRectangleOnScreen(Rect(0, 0, strength.width, strength.height), true)
        compose.waitForIdleIfShown()
        assertTrue("The strength of the artworks is on screen", wholeOnScreen(strength))
        assertTrue("«Закрыть» is on screen", UiDialogs.negative(dialog).wholeOnScreen)
    }

    /**
     * «Время: 09:00» opens a clock at the summary's time; the time chosen there is saved, the button then says it,
     * and the page is drawn again.
     */
    @Test fun theSummaryTimeChosenIsSavedAndSaidByItsButton() {
        dialogs.showNotifications()
        val root = shown().window!!.decorView
        assertTrue("«Время: 09:00» handled the tap", button(root, "Время: 09:00")!!.click())
        val clock = ShadowDialog.getLatestDialog() as TimePickerDialog
        clock.updateTime(SUMMARY_HOUR, SUMMARY_MINUTE)
        clock.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(LocalTime.of(SUMMARY_HOUR, SUMMARY_MINUTE), DailySummary.time(activity))
        assertEquals(listOf("render"), calls)
        assertNull(button(root, "Время: 09:00"))
        assertTrue("The button says the time chosen", button(root, "Время: 07:45")!!.enabled)
    }

    /** In English the button says the time chosen in English, as it said the time before it. */
    @Test fun theSummaryTimeChosenIsSaidInEnglish() {
        I18n.use(true)
        dialogs.showNotifications()
        val root = shown().window!!.decorView
        assertTrue("«Time: 09:00» handled the tap", button(root, "Time: 09:00")!!.click())
        val clock = ShadowDialog.getLatestDialog() as TimePickerDialog
        clock.updateTime(SUMMARY_HOUR, SUMMARY_MINUTE)
        clock.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Time: 07:45"), drawn(root).map { it.description }.filter { it.endsWith("07:45") })
    }

    @Test fun turningTheDailySummaryOnAsksForPermission() {
        dialogs.showNotifications()
        val daily = find(shown().window!!.decorView, Switch::class.java).single { it.text == "Ежедневная сводка" }
        daily.isChecked = false
        calls.clear()
        daily.isChecked = true
        assertEquals(listOf("permission", "render"), calls)
    }

    /** «Уведомления» shows its switch and «Готово», and nothing else to press; «Готово» closes it. */
    @Test fun notificationsCloseWithDoneAndChangeNothing() {
        dialogs.showNotifications()
        val notifications = shown()

        assertEquals("Уведомления", UiDialogs.title(notifications))
        assertEquals("Готово", UiDialogs.positive(notifications).text)
        assertFalse("No «Отмена»", UiDialogs.negative(notifications).shown)
        assertFalse("No third button", UiDialogs.neutral(notifications).shown)
        assertEquals(listOf("Ежедневная сводка"), switches(notifications))
        assertTrue(UiDialogs.positive(notifications).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(notifications.isShowing)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun notificationsAreDrawnByCompose() {
        dialogs.showNotifications()

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    /** In English: its title, its switch and «Done». */
    @Test fun notificationsAreSaidInEnglish() {
        I18n.use(true)
        dialogs.showNotifications()
        val notifications = shown()

        assertEquals("Notifications", UiDialogs.title(notifications))
        assertEquals("Done", UiDialogs.positive(notifications).text)
        assertEquals(listOf("Daily summary"), switches(notifications))
    }

    private companion object {
        /** What «О приложении» says, with the version the host gives. */
        const val ABOUT = "Coinfolio 3.2 — Vogue Edition\nВерсия 9.9.9\n\nЛичный портфель: криптовалюта и другие " +
            "активы. Данные хранятся в вашем аккаунте, ключи бирж — только на телефоне.\n\nFinance meets Art."

        /** The summary time chosen on the clock: 07:45. */
        const val SUMMARY_HOUR = 7
        const val SUMMARY_MINUTE = 45
    }
}
