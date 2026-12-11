package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SaidCrashReports
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.settings.SettingsItem
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * «Отчёты о сбоях»: nothing is sent until the user turns them on; the choice is kept and told to the crash reports
 * (Firebase Crashlytics in the app, a stand-in that writes down what it is told here) at once and at every start.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CrashReportsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val model = SettingsViewModel(AppContainer.of(activity).settings)
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val dialogs = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = model
        override fun question(): KitDialog.Builder = shower.question()
        override fun show(dialog: Dialog) = shower.show(dialog)
        override fun render() = Unit
        override fun recreate() = Unit
        override fun requestNotifications() = Unit
        override fun setAppearance(mode: String) = Unit
        override fun setDisplayCurrency(code: String) = Unit
        override fun formatChanged() = Unit
        override fun versionName() = "9.9.9"
    })

    @Before fun russian() = AppLanguage.use(false)

    @After fun restore() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        AppLanguage.use(false)
    }

    /** What the crash reports of the running app were told, in turn. */
    private fun said() = (AppContainer.of(app).crashReports as SaidCrashReports).said

    /** The dialog shown last, once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    private fun toggles(dialog: Dialog): List<String> =
        UiToggles.all(dialog.window!!.decorView).map { "${it.kind} ${it.label}${if (it.on) " ✓" else ""}" }

    private fun row() = model.state.value.rows.single { it.item == SettingsItem.CRASH_REPORTS }

    /** The choice in the settings' file, under its key: null before the user makes one. */
    private fun kept(): Boolean? = app.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE)
        .let { if (it.contains(KEY)) it.getBoolean(KEY, false) else null }

    @Test fun theAppStartsByTellingTheReportsTheyAreOff() {
        assertEquals(listOf("keep off"), said())
        assertFalse(model.crashReports())
        assertEquals("Не отправляются", row().subtitle.said(app))
        assertEquals(null, kept())
    }

    @Test fun theDialogSaysWhatIsSentAndClosesWithDone() {
        dialogs.showCrashReports()
        val dialog = shown()

        assertEquals("KitDialog", dialog.javaClass.simpleName)
        assertEquals("Отчёты о сбоях", UiDialogs.title(dialog))
        assertEquals(listOf("SWITCH Отправлять отчёты о сбоях"), toggles(dialog))
        assertTrue(texts(dialog).toString(), NOTE in texts(dialog))
        assertEquals("Готово", UiDialogs.positive(dialog).text)
        assertFalse("No «Отмена»", UiDialogs.negative(dialog).shown)
        assertFalse("No third button", UiDialogs.neutral(dialog).shown)
        assertTrue(UiDialogs.positive(dialog).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertEquals(listOf("keep off"), said())
    }

    @Test fun turnedOnTheChoiceIsKeptToldAndSaidByItsRow() {
        dialogs.showCrashReports()
        assertTrue(UiToggles.find(shown().window!!.decorView, SWITCH).click())

        assertTrue(UiToggles.find(shown().window!!.decorView, SWITCH).on)
        assertEquals(listOf("keep off", "choose on"), said())
        assertEquals(true, kept())
        assertEquals("Отправляются в Firebase Crashlytics", row().subtitle.said(app))

        assertTrue(UiToggles.find(shown().window!!.decorView, SWITCH).click())
        assertEquals(listOf("keep off", "choose on", "choose off"), said())
        assertEquals(false, kept())
        assertEquals("Не отправляются", row().subtitle.said(app))
    }

    @Test fun theDialogShowsTheChoiceKept() {
        model.setCrashReports(true)
        dialogs.showCrashReports()

        assertEquals(listOf("SWITCH Отправлять отчёты о сбоях ✓"), toggles(shown()))
    }

    /** The app's next start tells the crash reports the choice kept (the unit tests' app takes a new stand-in). */
    @Test fun theNextStartTellsTheChoiceKept() {
        model.setCrashReports(true)
        app.onCreate()
        assertEquals(listOf("keep on"), said())

        model.setCrashReports(false)
        app.onCreate()
        assertEquals(listOf("keep off"), said())
    }

    @Test fun inEnglish() {
        AppLanguage.use(true)
        dialogs.showCrashReports()
        val dialog = shown()

        assertEquals("Crash reports", UiDialogs.title(dialog))
        assertEquals(listOf("SWITCH Send crash reports"), toggles(dialog))
        assertTrue(texts(dialog).toString(), NOTE_EN in texts(dialog))
        assertEquals("Done", UiDialogs.positive(dialog).text)
        assertEquals("Not sent", row().subtitle.said(app))
        model.setCrashReports(true)
        assertEquals("Sent to Firebase Crashlytics", row().subtitle.said(app))
    }

    private companion object {
        const val SWITCH = "Отправлять отчёты о сбоях"
        const val KEY = SettingsRepository.KEY_CRASH_REPORTS
        const val NOTE = "Если приложение упадёт, отчёт уйдёт в Google Firebase Crashlytics: где в коде случился " +
            "сбой, текст ошибки, модель телефона, версия Android и идентификатор установки приложения. Записи " +
            "портфеля и ключи бирж приложение в отчёт не добавляет. Отправляются только сбои после включения; пока " +
            "выключено, ничего не отправляется, а сохранённые на телефоне отчёты удаляются."
        const val NOTE_EN = "If the app crashes, a report goes to Google Firebase Crashlytics: where in the code it " +
            "failed, the error text, the phone model, the Android version and the app's installation ID. The app " +
            "adds no portfolio records or exchange keys to it. Only crashes after you turn this on are sent; while " +
            "it is off, nothing is sent and reports kept on the phone are deleted."
    }
}
