package com.coinfolio.portfolio

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.coinfolio.portfolio.data.AccountDeletion
import com.coinfolio.portfolio.data.AccountGateway
import com.coinfolio.portfolio.data.CloudEraser
import com.coinfolio.portfolio.data.CloudTree
import com.google.firebase.FirebaseApp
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
        AppLanguage.use(false)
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
        AppLanguage.use(false)
        controller.pause().stop().destroy()
    }

    private fun openDialog(): Dialog? {
        @Suppress("UNCHECKED_CAST")
        val dialogs = fixture.get("accountDialogs") as List<Dialog>
        return dialogs.lastOrNull { it.isShowing }
    }

    @Test fun listShowsEverySectionWithItsCurrentValue() {
        for (title in listOf("Внешний вид", "Данные и источники", "Биржи и кошельки", "Язык", "Уведомления",
                "Резервная копия", "Аккаунт и синхронизация", "Отчёты о сбоях", "О приложении",
                "Отзыв и предложения"))
            compose.onNodeWithText(title).assertExists()
        compose.onNodeWithText("Светлая").assertExists()
        compose.onNodeWithText("Не отправляются").assertExists()
        // The fixture saves a read-only Binance key.
        compose.onNodeWithText("Подключено: Binance").assertExists()
        // The fixture ledger is loaded and nothing is pending.
        compose.onNodeWithText("✓ Синхронизировано").assertExists()
    }

    @Test fun backupRowOpensBackupActions() {
        compose.onNodeWithTag("settings.backup").performClick()
        val dialog = shown()
        assertEquals("Резервная копия", UiDialogs.title(dialog))
        assertEquals(listOf("Локальные версии", "Копия под паролем", "Экспорт JSON", "Импорт JSON", "Экспорт в Excel",
            "Импорт сделок (CSV)", "Выбрать папку для копий"), UiDialogs.items(dialog))
        assertEquals("Закрыть", UiDialogs.negative(dialog).text)
    }

    @Test fun theBackupActionsAreOfferedInEnglish() {
        AppLanguage.use(true)
        compose.onNodeWithTag("settings.backup").performClick()
        val dialog = shown()
        assertEquals("Backup", UiDialogs.title(dialog))
        assertEquals(listOf("Local versions", "Password-protected copy", "Export JSON", "Import JSON",
            "Export to Excel", "Import trades (CSV)", "Choose a backup folder"), UiDialogs.items(dialog))
        assertEquals("Close", UiDialogs.negative(dialog).text)
    }

    @Test fun theAccountAndBackupListsAreDrawnByCompose() {
        compose.onNodeWithTag("settings.account").performClick()
        val account = shown()
        assertEquals("KitDialog", account.javaClass.simpleName)
        account.dismiss()
        compose.onNodeWithTag("settings.backup").performClick()
        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    /** «Уведомления» opens its form in a dialog drawn by Compose, with «Готово» to close it. */
    @Test fun notificationsRowOpensTheNotifications() {
        compose.onNodeWithTag("settings.notifications").performClick()
        val dialog = shown()
        assertEquals("Уведомления", UiDialogs.title(dialog))
        assertEquals("Готово", UiDialogs.positive(dialog).text)
        assertEquals("KitDialog", dialog.javaClass.simpleName)
    }

    /** «Отзыв и предложения», the last row, opens a letter to the developer in a mail app (SettingsDialogsTest). */
    @Test fun feedbackRowOpensALetter() {
        compose.onNodeWithText("Письмо разработчику").assertExists()
        compose.onNodeWithTag("settings.feedback").performScrollTo().performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val letter = shadowOf(controller.get()).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, letter.action)
        assertEquals("mailto", Uri.parse(letter.dataString).scheme)
        assertEquals("Coinfolio: отзыв", letter.getStringExtra(Intent.EXTRA_SUBJECT))
    }

    /** «Отчёты о сбоях» opens its switch in a dialog drawn by Compose: off until the user turns it on. */
    @Test fun crashReportsRowOpensItsSwitch() {
        compose.onNodeWithTag("settings.crash_reports").performClick()
        val dialog = shown()
        assertEquals("Отчёты о сбоях", UiDialogs.title(dialog))
        assertFalse(UiToggles.find(dialog.window!!.decorView, "Отправлять отчёты о сбоях").on)
        assertEquals("Готово", UiDialogs.positive(dialog).text)
        assertEquals("KitDialog", dialog.javaClass.simpleName)
    }

    /** «Статистика использования» opens its switch the same way: off until the user turns it on. */
    @Test fun usageStatsRowOpensItsSwitch() {
        compose.onNodeWithTag("settings.usage_stats").performScrollTo().performClick()
        val dialog = shown()
        assertEquals("Статистика использования", UiDialogs.title(dialog))
        assertFalse(UiToggles.find(dialog.window!!.decorView, "Отправлять статистику использования").on)
        assertEquals("Готово", UiDialogs.positive(dialog).text)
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

    @Test fun accountRowShowsTheAccountSignOutAndDeletion() {
        compose.onNodeWithTag("settings.account").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = shown()
        // The fixture signs in as visual@example.invalid.
        assertEquals("Аккаунт и синхронизация\nvisual@example.invalid", UiDialogs.title(dialog))
        assertEquals(listOf("Выйти из аккаунта", "Удалить аккаунт и все данные"), UiDialogs.items(dialog))
        assertEquals("Закрыть", UiDialogs.negative(dialog).text)
        assertFalse("Nothing to agree to", UiDialogs.positive(dialog).shown)
    }

    @Test fun closingTheAccountListKeepsTheAccount() {
        compose.onNodeWithTag("settings.account").performClick()
        val dialog = shown()
        assertTrue(UiDialogs.negative(dialog).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("The list closed", dialog.isShowing)
        assertEquals("Nothing more was asked", dialog, shown())
    }

    /** «Удалить аккаунт и все данные» opens the deletion form; nothing is deleted before it is confirmed. */
    @Test fun deletingFromTheAccountListAsksFirst() {
        val steps = mutableListOf<String>()
        val gateway = object : AccountGateway {
            override fun uid() = "u"
            override fun lastSignIn() = System.currentTimeMillis()
            override suspend fun deleteUser() { steps += "delete user" }
        }
        val tree = object : CloudTree {
            override suspend fun ids(path: String) = emptyList<String>()
            override suspend fun delete(paths: List<String>) { steps += "erase" }
        }
        AppContainer.of(fixture.activity)
            .replaceAccountDeletion(AccountDeletion(gateway, CloudEraser(tree), { steps += "wipe" }))
        compose.onNodeWithTag("settings.account").performClick()
        val dialog = shown()
        assertTrue(UiDialogs.choose(dialog, 1))
        val form = shown()
        assertFalse("The list closed", dialog.isShowing)
        assertEquals("Удаление аккаунта", UiDialogs.title(form))
        assertEquals(emptyList<String>(), steps)
    }

    @Test fun signingOutFromTheAccountListAsksFirst() {
        compose.onNodeWithTag("settings.account").performClick()
        val dialog = shown()
        assertTrue(UiDialogs.choose(dialog, 0))
        val question = shown()
        assertFalse("The list closed", dialog.isShowing)
        assertEquals("Выйти из аккаунта?", UiDialogs.title(question))
    }

    @Test fun signingOutIsAskedInEnglish() {
        AppLanguage.use(true)
        compose.onNodeWithTag("settings.account").performClick()
        assertTrue(UiDialogs.choose(shown(), 0))
        val question = shown()
        assertEquals("Sign out?", UiDialogs.title(question))
        assertEquals(
            "The portfolio stays in your account. Signing in again requires the internet.",
            UiDialogs.message(question),
        )
        assertEquals("Sign out", UiDialogs.positive(question).text)
        assertEquals("Cancel", UiDialogs.negative(question).text)
    }

    @Test fun theAccountListIsOfferedInEnglish() {
        AppLanguage.use(true)
        compose.onNodeWithTag("settings.account").performClick()
        val dialog = shown()
        assertEquals("Account and sync\nvisual@example.invalid", UiDialogs.title(dialog))
        assertEquals(listOf("Sign out", "Delete account and all data"), UiDialogs.items(dialog))
        assertEquals("Close", UiDialogs.negative(dialog).text)
    }

    @Test fun dataRowOpensPricesAndSources() {
        compose.onNodeWithTag("settings.data").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = openDialog()
        assertEquals("Данные и источники", UiDialogs.title(dialog))
    }

    @Test fun refusedNotificationsTurnTheSummaryOffAndSayWhere() {
        val activity = fixture.activity
        DailySummary.setEnabled(activity, true)
        refuseNotifications(activity)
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
        refuseNotifications(fixture.activity)

        assertEquals("KitDialog", shown().javaClass.simpleName)
    }

    @Test fun refusedNotificationsAreExplainedInEnglish() {
        AppLanguage.use(true)
        refuseNotifications(fixture.activity)
        val refused = shown()
        assertEquals(shownText("Уведомления выключены"), UiDialogs.title(refused))
        assertEquals(shownText(NOTIFICATIONS_OFF), UiDialogs.message(refused))
        assertEquals("OK", UiDialogs.positive(refused).text)
    }

    /** The app asks for the notification permission and Android's permission screen answers no. */
    private fun refuseNotifications(activity: MainActivity) {
        activity.results.askNotifications()
        val asked = shadowOf(activity).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked.requestedPermissions.toList())
        activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions,
            intArrayOf(PackageManager.PERMISSION_DENIED))
        shadowOf(Looper.getMainLooper()).idle()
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
