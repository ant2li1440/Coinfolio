package com.coinfolio.portfolio.data

import android.content.Context
import android.content.pm.PackageManager
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.DailySummary
import com.coinfolio.portfolio.I18n

/** What the settings list shows, read from the same stores the app has always used. */
data class SettingsSnapshot(
    /** "light", "dark" or "system". */
    val theme: String,
    /** [I18n.RU], [I18n.EN] or [I18n.SYSTEM]. */
    val language: String,
    val dailySummary: Boolean,
    /** "HH:mm". */
    val dailySummaryTime: String,
    /** Titles of exchanges with a saved read-only key. */
    val connectedExchanges: List<String>,
    val version: String,
)

/** Reads device settings. Storage keys and files are unchanged; this only gathers them. */
open class SettingsRepository(private val context: Context) {
    open fun snapshot(): SettingsSnapshot = SettingsSnapshot(
        theme = AuroraTheme.getMode(context),
        language = I18n.mode(context),
        dailySummary = DailySummary.enabled(context) && DailySummary.permitted(context),
        dailySummaryTime = DailySummary.time(context).toString(),
        connectedExchanges = Exchanges.ALL.filter { Exchanges.connected(context, it) }.map { Exchanges.title(it) },
        version = versionName(),
    )

    private fun versionName(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (ignored: PackageManager.NameNotFoundException) {
        ""
    }
}
