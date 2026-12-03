package com.coinfolio.portfolio.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.data.SettingsSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Entries of the settings list, in display order. */
enum class SettingsItem { APPEARANCE, DATA, EXCHANGES, LANGUAGE, NOTIFICATIONS, BACKUP, ACCOUNT, ABOUT }

/** Colour role of a subtitle; the screen maps it to the palette. */
enum class Tone { MUTED, ACCENT, POSITIVE, NEGATIVE }

data class SettingsRow(val item: SettingsItem, val glyph: String, val title: String, val subtitle: String,
                       val tone: Tone = Tone.MUTED)

/** Sync line of the account row, set by the screen that owns the cloud connection. */
data class CloudStatus(val text: String, val tone: Tone)

data class SettingsUiState(val rows: List<SettingsRow>)

class SettingsViewModel(private val repository: SettingsRepository) : ViewModel() {
    private val snapshot = MutableStateFlow(repository.snapshot())
    private val cloud = MutableStateFlow(CloudStatus("", Tone.MUTED))

    val state: StateFlow<SettingsUiState> = combine(snapshot, cloud, ::rows)
        .stateIn(viewModelScope, SharingStarted.Eagerly, rows(snapshot.value, cloud.value))

    /** Re-reads the stores after a dialog changed something. */
    fun refresh() { snapshot.value = repository.snapshot() }

    fun setCloudStatus(text: String, tone: Tone) { cloud.value = CloudStatus(text, tone) }

    fun setTheme(mode: String) { repository.setTheme(mode); refresh() }
    fun setLanguage(mode: String) { repository.setLanguage(mode); refresh() }
    fun applyDisplayFormat() = repository.applyDisplayFormat()
    fun setRounded(on: Boolean) = repository.setRounded(on)
    fun setCurrency(code: String) = repository.setCurrency(code)
    fun autoPrices(): Boolean = repository.autoPrices()
    fun setAutoPrices(on: Boolean) = repository.setAutoPrices(on)
    fun priceMinutes(): Int = repository.priceMinutes()
    fun setPriceMinutes(minutes: Int) = repository.setPriceMinutes(minutes)
    fun setDailySummary(on: Boolean) { repository.setDailySummary(on); refresh() }
    fun setDailySummaryTime(hour: Int, minute: Int) { repository.setDailySummaryTime(hour, minute); refresh() }

    companion object {
        /** The list exactly as the View version built it. */
        @JvmStatic fun rows(s: SettingsSnapshot, cloud: CloudStatus): SettingsUiState {
            val theme = when (s.theme) { "light" -> "Светлая"; "dark" -> "Тёмная"; else -> "Авто · системная тема" }
            val language = when (s.language) { I18n.EN -> "English"; I18n.RU -> "Русский"; else -> "Как в системе" }
            val exchanges = if (s.connectedExchanges.isEmpty()) "Binance, OKX · только чтение"
                else I18n.t("Подключено: ", "Connected: ") + s.connectedExchanges.joinToString(", ")
            val notifications = if (s.dailySummary) "Ежедневная сводка в " + s.dailySummaryTime else "Выключены"
            return SettingsUiState(listOf(
                SettingsRow(SettingsItem.APPEARANCE, "sun", "Внешний вид", theme),
                SettingsRow(SettingsItem.DATA, "coins", "Данные и источники", "Текущие котировки, история"),
                SettingsRow(SettingsItem.EXCHANGES, "exchange", "Биржи", exchanges),
                SettingsRow(SettingsItem.LANGUAGE, "globe", "Язык", language),
                SettingsRow(SettingsItem.NOTIFICATIONS, "bell", "Уведомления", notifications),
                SettingsRow(SettingsItem.BACKUP, "cloud", "Резервная копия", "Автокопии и JSON"),
                SettingsRow(SettingsItem.ACCOUNT, "check", "Аккаунт и синхронизация", cloud.text, cloud.tone),
                SettingsRow(SettingsItem.ABOUT, "info", "О приложении", "Coinfolio " + s.version),
            ))
        }

        @JvmStatic fun factory(repository: SettingsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(repository) as T
            }
    }
}
