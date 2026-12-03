package com.coinfolio.portfolio.ui.settings

import com.coinfolio.portfolio.I18n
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

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val base = SettingsSnapshot("light", I18n.RU, false, "09:00", emptyList(), "3.2.2")

    private class FakeRepository(var next: SettingsSnapshot) : SettingsRepository(android.app.Application()) {
        override fun snapshot() = next
    }

    @Before fun main() { Dispatchers.setMain(UnconfinedTestDispatcher()); I18n.use(false) }

    @After fun reset() { Dispatchers.resetMain() }

    private fun subtitles(s: SettingsUiState) = s.rows.associate { it.item to it.subtitle }

    @Test fun rowsKeepTheirOrderTitlesAndSubtitles() {
        val rows = SettingsViewModel.rows(base, CloudStatus("✓ Синхронизировано", Tone.POSITIVE)).rows
        assertEquals(SettingsItem.values().toList(), rows.map { it.item })
        assertEquals(listOf("Внешний вид", "Данные и источники", "Биржи", "Язык", "Уведомления", "Резервная копия",
            "Аккаунт и синхронизация", "О приложении"), rows.map { it.title })
        assertEquals(listOf("Светлая", "Текущие котировки, история", "Binance, OKX · только чтение", "Русский",
            "Выключены", "Автокопии и JSON", "✓ Синхронизировано", "Coinfolio 3.2.2"), rows.map { it.subtitle })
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
        assertEquals("◷ Сохраняем…", account.subtitle)
        assertEquals(Tone.ACCENT, account.tone)
    }
}
