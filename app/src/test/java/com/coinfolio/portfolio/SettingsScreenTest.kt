package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The Compose settings list inside the real MainActivity: rows, values, and taps that open each section. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.set("selectedSection", "settings")
        fixture.invoke("render")
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After fun stop() {
        I18n.use(false)
        controller.pause().stop().destroy()
    }

    private fun openDialog(): Dialog? {
        @Suppress("UNCHECKED_CAST")
        val dialogs = fixture.get("accountDialogs") as List<Dialog>
        return dialogs.lastOrNull { it.isShowing }
    }

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out.add(v.text.toString())
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    @Test fun listShowsEverySectionWithItsCurrentValue() {
        for (title in listOf("Внешний вид", "Данные и источники", "Биржи", "Язык", "Уведомления",
                "Резервная копия", "Аккаунт и синхронизация", "О приложении"))
            compose.onNodeWithText(title).assertExists()
        compose.onNodeWithText("Светлая").assertExists()
        // The fixture saves a read-only Binance key.
        compose.onNodeWithText("Подключено: Binance").assertExists()
        // The fixture ledger is loaded and nothing is pending.
        compose.onNodeWithText("✓ Синхронизировано").assertExists()
    }

    @Test fun backupRowOpensBackupActions() {
        compose.onNodeWithTag("settings.backup").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = openDialog()
        assertNotNull("backup dialog", dialog)
        val labels = texts(dialog!!.window!!.decorView)
        assertNotNull(labels.firstOrNull { it == "Экспорт JSON" })
        assertNotNull(labels.firstOrNull { it == "Импорт JSON" })
    }

    @Test fun exchangesRowOpensExchangesPage() {
        compose.onNodeWithTag("settings.exchanges").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("exchanges", fixture.get("selectedSection"))
    }

    @Test fun cloudStatusFollowsPendingWrites() {
        fixture.set("outstanding", 1)
        fixture.invoke("updateCloudStatus")
        compose.onNodeWithText("◷ Сохраняем…").assertExists()
    }

    private fun latest() = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog() as android.app.AlertDialog

    @Test fun accountRowShowsTheAccountAndSignOut() {
        compose.onNodeWithTag("settings.account").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = latest()
        // The fixture signs in as visual@example.invalid.
        assertEquals("Аккаунт и синхронизация\nvisual@example.invalid", UiDialogs.title(dialog))
        assertEquals("Выйти из аккаунта", dialog.listView.adapter.getItem(0).toString())
    }

    @Test fun dataRowOpensPricesAndSources() {
        compose.onNodeWithTag("settings.data").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = openDialog() as android.app.AlertDialog
        assertEquals("Данные и источники", UiDialogs.title(dialog))
    }

    @Test fun refusedNotificationsTurnTheSummaryOffAndSayWhere() {
        val activity = fixture.activity
        DailySummary.setEnabled(activity, true)
        activity.onRequestPermissionsResult(SettingsPage.NOTIFICATIONS,
            arrayOf("android.permission.POST_NOTIFICATIONS"),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, DailySummary.enabled(activity))
        val refused = shown()
        assertEquals("Уведомления выключены", UiDialogs.title(refused))
        assertEquals(NOTIFICATIONS_OFF, UiDialogs.message(refused))
        assertEquals("Понятно", UiDialogs.positive(refused).text)
        assertFalse("Nothing to go back to", UiDialogs.negative(refused).shown)
        UiDialogs.positive(refused).press()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(refused.isShowing)
    }

    @Test fun refusedNotificationsAreExplainedByCompose() {
        fixture.activity.onRequestPermissionsResult(SettingsPage.NOTIFICATIONS,
            arrayOf("android.permission.POST_NOTIFICATIONS"),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    @Test fun refusedNotificationsAreExplainedInEnglish() {
        I18n.use(true)
        fixture.activity.onRequestPermissionsResult(SettingsPage.NOTIFICATIONS,
            arrayOf("android.permission.POST_NOTIFICATIONS"),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
        val refused = shown()
        assertEquals(I18n.tr("Уведомления выключены"), UiDialogs.title(refused))
        assertEquals(I18n.tr(NOTIFICATIONS_OFF), UiDialogs.message(refused))
        assertEquals("OK", UiDialogs.positive(refused).text)
    }

    /** The dialog shown last (drawn by Compose or not), once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    private companion object {
        const val NOTIFICATIONS_OFF = "Android не разрешил приложению показывать уведомления. " +
            "Включить их можно в настройках телефона: Приложения → Coinfolio → Уведомления."
    }
}
