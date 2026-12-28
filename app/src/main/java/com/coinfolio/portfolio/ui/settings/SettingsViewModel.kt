package com.coinfolio.portfolio.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinfolio.portfolio.Language
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.data.SettingsSnapshot
import com.coinfolio.portfolio.listed
import com.coinfolio.portfolio.ui.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Entries of the settings list, in display order. */
enum class SettingsItem {
    APPEARANCE, SECTIONS, DATA, EXCHANGES, SECURITY, LANGUAGE, NOTIFICATIONS, BACKUP, ACCOUNT, CRASH_REPORTS,
    USAGE_STATS, ABOUT, FEEDBACK
}

/** Colour role of a subtitle; the screen maps it to the palette. */
enum class Tone { MUTED, ACCENT, POSITIVE, NEGATIVE }

/** A row of the list: its [title] one of the app's texts, its [subtitle] said by the screen in the app's language. */
data class SettingsRow(val item: SettingsItem, val glyph: String, @StringRes val title: Int, val subtitle: UiText,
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
    fun eyeKeepsPercents(): Boolean = repository.eyeKeepsPercents()
    fun setEyeKeepsPercents(on: Boolean) = repository.setEyeKeepsPercents(on)
    fun setDailySummary(on: Boolean) { repository.setDailySummary(on); refresh() }
    fun setDailySummaryTime(hour: Int, minute: Int) { repository.setDailySummaryTime(hour, minute); refresh() }
    fun crashReports(): Boolean = repository.crashReportsOn()
    fun setCrashReports(on: Boolean) { repository.setCrashReports(on); refresh() }
    fun usageStats(): Boolean = repository.usageStatsOn()
    fun setUsageStats(on: Boolean) { repository.setUsageStats(on); refresh() }

    companion object {
        /** The list exactly as the View version built it, its texts in the app's resources. */
        @JvmStatic fun rows(s: SettingsSnapshot, cloud: CloudStatus): SettingsUiState {
            val theme = when (s.theme) {
                "light" -> R.string.theme_light
                "dark" -> R.string.theme_dark
                else -> R.string.theme_system
            }
            val language = Language.of(s.language)?.let { UiText.Made(it.title) }
                ?: UiText.Resource(R.string.language_system)
            val sections = if (s.hiddenSections == 0) UiText.Resource(R.string.sections_shown_all)
                else UiText.Resource(R.string.sections_hidden, listOf(s.hiddenSections))
            val connected = s.connectedExchanges.listed()
            val exchanges = if (s.connectedExchanges.isEmpty()) UiText.Resource(R.string.settings_exchanges_none)
                else UiText.Resource(R.string.settings_exchanges_connected, listOf(connected))
            val notifications =
                if (s.dailySummary) UiText.Resource(R.string.daily_summary_at, listOf(s.dailySummaryTime))
                else UiText.Resource(R.string.notifications_off)
            val crashReports =
                UiText.Resource(if (s.crashReports) R.string.crash_reports_on else R.string.crash_reports_off)
            val usageStats = UiText.Resource(if (s.usageStats) R.string.usage_stats_on else R.string.usage_stats_off)
            return SettingsUiState(listOf(
                SettingsRow(SettingsItem.APPEARANCE, "sun", R.string.appearance, UiText.Resource(theme)),
                SettingsRow(SettingsItem.SECTIONS, "sections", R.string.sections, sections),
                SettingsRow(SettingsItem.DATA, "coins", R.string.data_and_sources,
                    UiText.Resource(R.string.settings_data_summary)),
                SettingsRow(SettingsItem.EXCHANGES, "exchange", R.string.connections_title, exchanges),
                SettingsRow(SettingsItem.SECURITY, "shield", R.string.security,
                    UiText.Resource(if (s.appLock) R.string.settings_lock_on else R.string.settings_lock_off)),
                SettingsRow(SettingsItem.LANGUAGE, "globe", R.string.language, language),
                SettingsRow(SettingsItem.NOTIFICATIONS, "bell", R.string.notifications, notifications),
                SettingsRow(SettingsItem.BACKUP, "cloud", R.string.backup,
                    UiText.Resource(R.string.settings_backup_summary)),
                SettingsRow(SettingsItem.ACCOUNT, "check", R.string.account_and_sync, UiText.Made(cloud.text),
                    cloud.tone),
                SettingsRow(SettingsItem.CRASH_REPORTS, "upload", R.string.crash_reports, crashReports),
                SettingsRow(SettingsItem.USAGE_STATS, "chart", R.string.usage_stats, usageStats),
                SettingsRow(SettingsItem.ABOUT, "info", R.string.about, UiText.Made("Coinfolio " + s.version)),
                SettingsRow(SettingsItem.FEEDBACK, "receipt", R.string.feedback,
                    UiText.Resource(R.string.feedback_summary)),
            ))
        }

        @JvmStatic fun factory(repository: SettingsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(repository) as T
            }
    }
}
