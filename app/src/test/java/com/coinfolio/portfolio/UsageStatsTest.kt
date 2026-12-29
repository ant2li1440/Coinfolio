package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SaidUsageStats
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
 * «Статистика использования»: nothing is collected until the user turns it on; the choice is kept and told to the
 * statistics (Google Analytics for Firebase in the app, a stand-in that writes down what it is told here) at once and
 * at every start.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UsageStatsTest {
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

    /** What the statistics of use of the running app were told, in turn. */
    private fun said() = (AppContainer.of(app).usageStats as SaidUsageStats).said

    /** The dialog shown last, once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    private fun toggles(dialog: Dialog): List<String> =
        UiToggles.all(dialog.window!!.decorView).map { "${it.kind} ${it.label}${if (it.on) " ✓" else ""}" }

    private fun row() = model.state.value.rows.single { it.item == SettingsItem.USAGE_STATS }

    /** The choice in the settings' file, under its key: null before the user makes one. */
    private fun kept(): Boolean? = app.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE)
        .let { if (it.contains(KEY)) it.getBoolean(KEY, false) else null }

    @Test fun theAppStartsByTellingTheStatisticsTheyAreOff() {
        assertEquals(listOf("keep off"), said())
        assertFalse(model.usageStats())
        assertEquals("Не отправляется", row().subtitle.said(app))
        assertEquals(null, kept())
    }

    @Test fun theDialogSaysWhatIsSentAndClosesWithDone() {
        dialogs.showUsageStats()
        val dialog = shown()

        assertEquals("KitDialog", dialog.javaClass.simpleName)
        assertEquals("Статистика использования", UiDialogs.title(dialog))
        assertEquals(listOf("SWITCH Отправлять статистику использования"), toggles(dialog))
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
        dialogs.showUsageStats()
        assertTrue(UiToggles.find(shown().window!!.decorView, SWITCH).click())

        assertTrue(UiToggles.find(shown().window!!.decorView, SWITCH).on)
        assertEquals(listOf("keep off", "choose on"), said())
        assertEquals(true, kept())
        assertEquals("Отправляется в Google Analytics", row().subtitle.said(app))

        assertTrue(UiToggles.find(shown().window!!.decorView, SWITCH).click())
        assertEquals(listOf("keep off", "choose on", "choose off"), said())
        assertEquals(false, kept())
        assertEquals("Не отправляется", row().subtitle.said(app))
    }

    @Test fun theDialogShowsTheChoiceKept() {
        model.setUsageStats(true)
        dialogs.showUsageStats()

        assertEquals(listOf("SWITCH Отправлять статистику использования ✓"), toggles(shown()))
    }

    /** The app's next start tells the statistics of use the choice kept (the unit tests' app takes a new stand-in). */
    @Test fun theNextStartTellsTheChoiceKept() {
        model.setUsageStats(true)
        app.onCreate()
        assertEquals(listOf("keep on"), said())

        model.setUsageStats(false)
        app.onCreate()
        assertEquals(listOf("keep off"), said())
    }

    @Test fun inEnglish() {
        AppLanguage.use(true)
        dialogs.showUsageStats()
        val dialog = shown()

        assertEquals("Usage statistics", UiDialogs.title(dialog))
        assertEquals(listOf("SWITCH Send usage statistics"), toggles(dialog))
        assertTrue(texts(dialog).toString(), NOTE_EN in texts(dialog))
        assertEquals("Done", UiDialogs.positive(dialog).text)
        assertEquals("Not sent", row().subtitle.said(app))
        model.setUsageStats(true)
        assertEquals("Sent to Google Analytics", row().subtitle.said(app))
    }

    private companion object {
        const val SWITCH = "Отправлять статистику использования"
        const val KEY = SettingsRepository.KEY_USAGE_STATS
        const val NOTE = "Если включить, в Google Analytics для Firebase уходит, какие экраны открываются: только " +
            "название экрана, например portfolio или settings, и как прошло добавление покупки: сохранена она или " +
            "форма закрыта, и на каком поле. Без сумм, монет, дат, портфелей и адресов. Вместе с этим " +
            "Google получает модель телефона, версии Android и приложения, язык, страну и город по сети и " +
            "идентификатор установки приложения. Рекламный идентификатор не собирается. Пока выключено, ничего не " +
            "собирается; при выключении собранное на телефоне удаляется, а идентификатор установки сбрасывается."
        const val NOTE_EN = "When this is on, Google Analytics for Firebase is told which screens are opened: only " +
            "the screen's name, such as portfolio or settings, and how adding a purchase went: saved, or the form " +
            "closed and at which field. No amounts, coins, dates, portfolios or addresses. With " +
            "it Google receives the phone model, the Android and app versions, the language, the country and city " +
            "from the network and the app's install ID. The advertising ID is not collected. While this is off " +
            "nothing is collected; turning it off deletes what was collected on the phone and resets the install ID."
    }
}
