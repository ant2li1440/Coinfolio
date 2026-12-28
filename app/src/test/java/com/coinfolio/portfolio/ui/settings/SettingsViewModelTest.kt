package com.coinfolio.portfolio.ui.settings

import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Language
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.data.SaidCrashReports
import com.coinfolio.portfolio.data.SaidUsageStats
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.data.SettingsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The settings list as the view model builds it, its texts said as the screen says them (in the app's language). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsViewModelTest {
    private val base = SettingsSnapshot("light", Language.RU.code, false, "09:00", emptyList(), "3.2.2")

    private class FakeRepository(var next: SettingsSnapshot) :
        SettingsRepository(android.app.Application(), ::SaidCrashReports, ::SaidUsageStats) {
        override fun snapshot() = next
    }

    @Before fun main() { Dispatchers.setMain(UnconfinedTestDispatcher()); AppLanguage.use(false) }

    @After fun reset() { Dispatchers.resetMain(); AppLanguage.use(false) }

    private val app get() = RuntimeEnvironment.getApplication()

    private fun titles(s: SettingsUiState) = s.rows.map { Texts.get(app, it.title) }

    private fun subtitles(s: SettingsUiState) = s.rows.associate { it.item to it.subtitle.said(app) }

    @Test fun rowsKeepTheirOrderTitlesAndSubtitles() {
        val rows = SettingsViewModel.rows(base, CloudStatus("✓ Синхронизировано", Tone.POSITIVE)).rows
        assertEquals(SettingsItem.values().toList(), rows.map { it.item })
        assertEquals(listOf("Внешний вид", "Разделы", "Данные и источники", "Биржи и кошельки",
            "Безопасность", "Язык", "Уведомления", "Резервная копия", "Аккаунт и синхронизация", "Отчёты о сбоях",
            "Статистика использования", "О приложении", "Отзыв и предложения"),
            titles(SettingsUiState(rows)))
        assertEquals(listOf("Светлая", "Показаны все", "Текущие котировки, история", "Binance, OKX · только чтение",
            "Вход в приложение не защищён", "Русский", "Выключены", "Автокопии и JSON",
            "✓ Синхронизировано", "Не отправляются",
            "Не отправляется", "Coinfolio 3.2.2", "Письмо разработчику"),
            rows.map { it.subtitle.said(app) })
        assertEquals(Tone.POSITIVE, rows.single { it.item == SettingsItem.ACCOUNT }.tone)
    }

    @Test fun subtitlesFollowTheSettings() {
        val settings = base.copy(theme = "system", language = Language.EN.code, dailySummary = true,
            dailySummaryTime = "21:30", connectedExchanges = listOf("Binance", "OKX"), crashReports = true,
            usageStats = true, appLock = true, hiddenSections = 2)
        val s = subtitles(SettingsViewModel.rows(settings, CloudStatus("", Tone.MUTED)))
        assertEquals("Авто · системная тема", s[SettingsItem.APPEARANCE])
        assertEquals("Вход по отпечатку или коду телефона", s[SettingsItem.SECURITY])
        assertEquals("English", s[SettingsItem.LANGUAGE])
        assertEquals("Скрыто: 2", s[SettingsItem.SECTIONS])
        assertEquals("Ежедневная сводка в 21:30", s[SettingsItem.NOTIFICATIONS])
        assertEquals("Подключено: Binance, OKX", s[SettingsItem.EXCHANGES])
        assertEquals("Отправляются в Firebase Crashlytics", s[SettingsItem.CRASH_REPORTS])
        assertEquals("Отправляется в Google Analytics", s[SettingsItem.USAGE_STATS])
        val none = CloudStatus("", Tone.MUTED)
        val dark = subtitles(SettingsViewModel.rows(base.copy(theme = "dark"), none))
        assertEquals("Тёмная", dark[SettingsItem.APPEARANCE])
        val system = subtitles(SettingsViewModel.rows(base.copy(language = AppLanguage.SYSTEM), none))
        assertEquals("Как в системе", system[SettingsItem.LANGUAGE])
    }

    @Test fun stateFollowsRefreshAndCloudStatus() {
        val repository = FakeRepository(base)
        val model = SettingsViewModel(repository)
        assertEquals("Светлая", subtitles(model.state.value)[SettingsItem.APPEARANCE])
        repository.next = base.copy(theme = "dark")
        assertEquals("Светлая", subtitles(model.state.value)[SettingsItem.APPEARANCE])
        model.refresh()
        assertEquals("Тёмная", subtitles(model.state.value)[SettingsItem.APPEARANCE])
        model.setCloudStatus("◷ Сохраняем…", Tone.ACCENT)
        val account = model.state.value.rows.single { it.item == SettingsItem.ACCOUNT }
        assertEquals("◷ Сохраняем…", account.subtitle.said(app))
        assertEquals(Tone.ACCENT, account.tone)
    }

    /** Rows built while the app was in Russian say their texts in English once it is in English, as rows built then. */
    @Test fun inEnglishTheRowsSayTheirTextsInEnglish() {
        val sync = CloudStatus("✓ Синхронизировано", Tone.POSITIVE)
        val snapshots = listOf(base, base.copy(theme = "dark", language = Language.EN.code, dailySummary = true,
            dailySummaryTime = "21:30", connectedExchanges = listOf("Binance", "OKX"), crashReports = true,
            usageStats = true),
            base.copy(theme = "system", language = AppLanguage.SYSTEM))
        for (snapshot in snapshots) {
            AppLanguage.use(false)
            val state = SettingsViewModel.rows(snapshot, sync)
            AppLanguage.use(true)
            val english = SettingsViewModel.rows(snapshot, sync)
            assertEquals(titles(english) + subtitles(english).values, titles(state) + subtitles(state).values)
        }
        AppLanguage.use(true)
        // The cloud's status is a text said when it changes, in the language the app shows then.
        val state = SettingsViewModel.rows(snapshots[1], CloudStatus("✓ Synced", Tone.POSITIVE))
        assertEquals(listOf("Appearance", "Sections", "Data and sources", "Exchanges and wallets", "Security",
            "Language", "Notifications", "Backup", "Account and sync", "Crash reports", "Usage statistics",
            "About", "Feedback"),
            titles(state))
        assertEquals(listOf("Dark", "All shown", "Current quotes, history", "Connected: Binance, OKX",
            "The app opens without a lock", "English",
            "Daily summary at 21:30", "Auto backups and JSON", "✓ Synced", "Sent to Firebase Crashlytics",
            "Sent to Google Analytics", "Coinfolio 3.2.2", "Email the developer"),
            subtitles(state).values.toList())
    }
}
