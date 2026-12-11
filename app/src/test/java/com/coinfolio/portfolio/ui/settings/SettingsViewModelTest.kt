package com.coinfolio.portfolio.ui.settings

import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.Texts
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
    private val base = SettingsSnapshot("light", I18n.RU, false, "09:00", emptyList(), "3.2.2")

    private class FakeRepository(var next: SettingsSnapshot) : SettingsRepository(android.app.Application()) {
        override fun snapshot() = next
    }

    @Before fun main() { Dispatchers.setMain(UnconfinedTestDispatcher()); I18n.use(false) }

    @After fun reset() { Dispatchers.resetMain(); I18n.use(false) }

    private val app get() = RuntimeEnvironment.getApplication()

    private fun titles(s: SettingsUiState) = s.rows.map { Texts.get(app, it.title) }

    private fun subtitles(s: SettingsUiState) = s.rows.associate { it.item to it.subtitle.said(app) }

    @Test fun rowsKeepTheirOrderTitlesAndSubtitles() {
        val rows = SettingsViewModel.rows(base, CloudStatus("✓ Синхронизировано", Tone.POSITIVE)).rows
        assertEquals(SettingsItem.values().toList(), rows.map { it.item })
        assertEquals(listOf("Внешний вид", "Данные и источники", "Биржи", "Язык", "Уведомления", "Резервная копия",
            "Аккаунт и синхронизация", "О приложении"), titles(SettingsUiState(rows)))
        assertEquals(listOf("Светлая", "Текущие котировки, история", "Binance, OKX · только чтение", "Русский",
            "Выключены", "Автокопии и JSON", "✓ Синхронизировано", "Coinfolio 3.2.2"),
            rows.map { it.subtitle.said(app) })
        assertEquals(Tone.POSITIVE, rows.single { it.item == SettingsItem.ACCOUNT }.tone)
    }

    @Test fun subtitlesFollowTheSettings() {
        val s = subtitles(SettingsViewModel.rows(base.copy(theme = "system", language = I18n.EN, dailySummary = true,
            dailySummaryTime = "21:30", connectedExchanges = listOf("Binance", "OKX")), CloudStatus("", Tone.MUTED)))
        assertEquals("Авто · системная тема", s[SettingsItem.APPEARANCE])
        assertEquals("English", s[SettingsItem.LANGUAGE])
        assertEquals("Ежедневная сводка в 21:30", s[SettingsItem.NOTIFICATIONS])
        assertEquals("Подключено: Binance, OKX", s[SettingsItem.EXCHANGES])
        val none = CloudStatus("", Tone.MUTED)
        val dark = subtitles(SettingsViewModel.rows(base.copy(theme = "dark"), none))
        assertEquals("Тёмная", dark[SettingsItem.APPEARANCE])
        val system = subtitles(SettingsViewModel.rows(base.copy(language = I18n.SYSTEM), none))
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

    /**
     * What the list said in English before its texts moved to the resources: what the dictionary made of its Russian,
     * and the connected exchanges as their row said them itself (I18n.t: «Connected: »), not by the dictionary.
     */
    private fun saidBefore(russian: String): String =
        if (russian.startsWith(CONNECTED)) "Connected: " + russian.removePrefix(CONNECTED) else I18n.tr(russian)!!

    /**
     * The subtitles the list says from the app's texts: not the account's, the cloud's status, a text said when it
     * changes, in the language the app shows then, and shown as given.
     */
    private fun fromTheAppsTexts(s: SettingsUiState) = subtitles(s).filterKeys { it != SettingsItem.ACCOUNT }.values

    /** In English the list says what it said before its texts moved to the resources. */
    @Test fun inEnglishTheRowsSayWhatTheDictionarySaid() {
        val sync = CloudStatus("✓ Синхронизировано", Tone.POSITIVE)
        val snapshots = listOf(base, base.copy(theme = "dark", language = I18n.EN, dailySummary = true,
            dailySummaryTime = "21:30", connectedExchanges = listOf("Binance", "OKX")),
            base.copy(theme = "system", language = I18n.SYSTEM))
        for (snapshot in snapshots) {
            I18n.use(false)
            val state = SettingsViewModel.rows(snapshot, sync)
            val russian = titles(state) + fromTheAppsTexts(state)
            I18n.use(true)
            assertEquals(russian.map(::saidBefore), titles(state) + fromTheAppsTexts(state))
        }
        I18n.use(true)
        // The cloud's status is a text said when it changes, in the language the app shows then.
        val state = SettingsViewModel.rows(snapshots[1], CloudStatus("✓ Synced", Tone.POSITIVE))
        assertEquals(listOf("Appearance", "Data and sources", "Exchanges", "Language", "Notifications", "Backup",
            "Account and sync", "About"), titles(state))
        assertEquals(listOf("Dark", "Current quotes, history", "Connected: Binance, OKX", "English",
            "Daily summary at 21:30", "Auto backups and JSON", "✓ Synced", "Coinfolio 3.2.2"),
            subtitles(state).values.toList())
    }
}

/** How the connected exchanges' row begins in Russian. */
private const val CONNECTED = "Подключено: "
