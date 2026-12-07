package com.coinfolio.portfolio

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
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
        override fun dialog(): AlertDialog.Builder = shower.builder()
        override fun show(dialog: AlertDialog) = shower.show(dialog)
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
        compose.waitForIdle()
        Formats.rounded = rounded
        Formats.currency = currency
    }

    private fun latest(): AlertDialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    private fun <T : View> find(v: View, type: Class<T>, out: MutableList<T> = mutableListOf()): List<T> {
        if (type.isInstance(v)) out += type.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), type, out)
        return out
    }

    @Test fun aboutShowsTheVersion() {
        dialogs.showAbout()
        val message = find(latest().window!!.decorView, TextView::class.java).map { it.text.toString() }
        assertTrue(message.any { it.contains("Версия 9.9.9") })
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
            compose.waitForIdle()
        }
        assertEquals(listOf("Валюта: USD, выбрано"), chosen())
        choose("EUR")
        assertEquals(listOf("currency EUR"), calls)
        assertEquals(listOf("Валюта: EUR, выбрано"), chosen())
        choose("USD")
        assertEquals(listOf("currency EUR", "currency USD"), calls)
        assertEquals(listOf("Валюта: USD, выбрано"), chosen())
    }

    @Test fun turningTheDailySummaryOnAsksForPermission() {
        dialogs.showNotifications()
        val daily = find(latest().window!!.decorView, Switch::class.java).single { it.text == "Ежедневная сводка" }
        daily.isChecked = false
        calls.clear()
        daily.isChecked = true
        assertEquals(listOf("permission", "render"), calls)
    }
}
