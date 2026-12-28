package com.coinfolio.portfolio.data

import android.content.Context
import android.content.pm.PackageManager
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.DailySummary
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.HomeSection
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.domain.QuoteRefreshPolicy

/** What the settings list shows, read from the same stores the app has always used. */
data class SettingsSnapshot(
    /** "light", "dark" or "system". */
    val theme: String,
    /** The code of a [Language] or [AppLanguage.SYSTEM]. */
    val language: String,
    val dailySummary: Boolean,
    /** "HH:mm". */
    val dailySummaryTime: String,
    /** Titles of exchanges with a saved read-only key. */
    val connectedExchanges: List<String>,
    val version: String,
    /** The user agreed to send crash reports («Отчёты о сбоях»); off until they do. */
    val crashReports: Boolean = false,
    /** The user agreed to send statistics of the app's use («Статистика использования»); off until they do. */
    val usageStats: Boolean = false,
    /** The app is opened only by the owner the phone recognised ([AppLock]). */
    val appLock: Boolean = false,
    /** How many sections the user has taken off the home page ([HomeSection]). */
    val hiddenSections: Int = 0,
)

/**
 * Device settings: reads and writes them in the stores the app has always used, with the
 * same file names and keys, so existing installs keep every choice. [crashReports] and [usageStats] are told of
 * the choices about crash reports and statistics of use.
 */
open class SettingsRepository(
    private val context: Context,
    private val crashReports: () -> CrashReports,
    private val usageStats: () -> UsageStats,
) {
    private val device get() = context.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)

    open fun snapshot(): SettingsSnapshot = SettingsSnapshot(
        theme = AuroraTheme.getMode(context),
        language = AppLanguage.mode(context),
        dailySummary = DailySummary.enabled(context) && DailySummary.permitted(context),
        dailySummaryTime = DailySummary.time(context).toString(),
        connectedExchanges = Exchanges.ALL.filter { Exchanges.connected(context, it) }.map { Exchanges.title(it) },
        version = versionName(),
        crashReports = crashReportsOn(),
        usageStats = usageStatsOn(),
        appLock = AppLock.isOn(context),
        hiddenSections = hiddenSections().size,
    )

    // ------------------------------------------------------------------ display

    /** Applies the saved rounding and display currency to [Formats]; called once at start. */
    open fun applyDisplayFormat() {
        Formats.rounded = device.getBoolean(KEY_ROUND, false)
        Formats.currency = device.getString(KEY_CURRENCY, "USD") ?: "USD"
    }

    open fun setRounded(on: Boolean) {
        Formats.rounded = on
        device.edit().putBoolean(KEY_ROUND, on).apply()
    }

    open fun setCurrency(code: String) {
        Formats.currency = code
        device.edit().putString(KEY_CURRENCY, code).apply()
    }

    /** "light", "dark" or "system"; the caller applies it to the open screen. */
    open fun setTheme(mode: String) = AuroraTheme.setMode(context, mode)

    open fun setLanguage(mode: String) = AppLanguage.setMode(context, mode)

    // ------------------------------------------------------------------ the eye

    /** Whether the eye that hides the amounts leaves the percents; it hides them too until this is chosen. */
    open fun eyeKeepsPercents(): Boolean = device.getBoolean(KEY_EYE_KEEPS_PERCENTS, false)

    open fun setEyeKeepsPercents(on: Boolean) { device.edit().putBoolean(KEY_EYE_KEEPS_PERCENTS, on).apply() }

    // ------------------------------------------------------------------ the home page

    /** The sections the user has taken off the home page; none until they do. */
    open fun hiddenSections(): Set<HomeSection> {
        val names = device.getStringSet(KEY_HIDDEN_SECTIONS, null).orEmpty()
        return HomeSection.entries.filter { it.page in names }.toSet()
    }

    /** The row of [section] is on the home page while it has something to show ([on]), or never. */
    open fun showSection(section: HomeSection, on: Boolean) {
        val hidden = if (on) hiddenSections() - section else hiddenSections() + section
        device.edit().putStringSet(KEY_HIDDEN_SECTIONS, hidden.map { it.page }.toSet()).apply()
    }

    // ------------------------------------------------------------------ collectibles

    /** Whether the pictures of collectibles are loaded by themselves; none is until the user turns it on. */
    open fun nftPictures(): Boolean = device.getBoolean(KEY_NFT_PICTURES, false)

    open fun setNftPictures(on: Boolean) { device.edit().putBoolean(KEY_NFT_PICTURES, on).apply() }

    // ------------------------------------------------------------------ quotes

    open fun autoPrices(): Boolean = device.getBoolean(KEY_AUTO_PRICES, true)

    open fun setAutoPrices(on: Boolean) { device.edit().putBoolean(KEY_AUTO_PRICES, on).apply() }

    /** Refresh interval in minutes, one of [QuoteRefreshPolicy]'s choices. */
    open fun priceMinutes(): Int = QuoteRefreshPolicy.minutes(device.getInt(KEY_PRICE_MINUTES, 5))

    open fun setPriceMinutes(minutes: Int) { device.edit().putInt(KEY_PRICE_MINUTES, minutes).apply() }

    // ------------------------------------------------------------------ portfolio list

    /** [PortfolioAnalytics.SORT_SHARE] (default) or [PortfolioAnalytics.SORT_RANK]. */
    open fun portfolioSort(): String =
        if (device.getString(KEY_PORTFOLIO_SORT, null) == PortfolioAnalytics.SORT_RANK) PortfolioAnalytics.SORT_RANK
        else PortfolioAnalytics.SORT_SHARE

    open fun setPortfolioSort(sort: String) { device.edit().putString(KEY_PORTFOLIO_SORT, sort).apply() }

    // ------------------------------------------------------------------ notifications

    open fun setDailySummary(on: Boolean) = DailySummary.setEnabled(context, on)

    open fun setDailySummaryTime(hour: Int, minute: Int) = DailySummary.setTime(context, hour, minute)

    /** Whether the user is reminded on the eve of an unlock of a coin they have; off until they turn it on. */
    open fun unlockReminders(): Boolean = device.getBoolean(KEY_UNLOCK_REMINDERS, false)

    open fun setUnlockReminders(on: Boolean) { device.edit().putBoolean(KEY_UNLOCK_REMINDERS, on).apply() }

    // ------------------------------------------------------------------ crash reports

    /** Whether the user agreed to send crash reports; no one has until they turn them on. */
    open fun crashReportsOn(): Boolean = device.getBoolean(KEY_CRASH_REPORTS, false)

    /** The user's choice: kept, then told to the crash reports, which never send what was written down before. */
    open fun setCrashReports(on: Boolean) {
        device.edit().putBoolean(KEY_CRASH_REPORTS, on).apply()
        crashReports().choose(on)
    }

    /** At every start of the app: the crash reports are told the choice kept here. */
    open fun applyCrashReports() = crashReports().keep(crashReportsOn())

    // ------------------------------------------------------------------ statistics of use

    /** Whether the user agreed to send statistics of the app's use; no one has until they turn them on. */
    open fun usageStatsOn(): Boolean = device.getBoolean(KEY_USAGE_STATS, false)

    /** The user's choice: kept, then told to the statistics, which forget what they kept when turned off. */
    open fun setUsageStats(on: Boolean) {
        device.edit().putBoolean(KEY_USAGE_STATS, on).apply()
        usageStats().choose(on)
    }

    /** At every start of the app: the statistics are told the choice kept here. */
    open fun applyUsageStats() = usageStats().keep(usageStatsOn())

    private fun versionName(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (ignored: PackageManager.NameNotFoundException) {
        ""
    }

    companion object {
        /**
         * The preferences file of the first versions, created by Activity.getPreferences() in
         * MainActivity. The name is fixed here so the activity can change without losing it.
         */
        const val DEVICE_PREFS = "MainActivity"
        const val KEY_ROUND = "roundAmounts"
        const val KEY_CURRENCY = "displayCurrency"
        const val KEY_AUTO_PRICES = "autoMarketPrices"
        const val KEY_PRICE_MINUTES = "priceMinutes"
        const val KEY_PORTFOLIO_SORT = "portfolioSort"
        const val KEY_CRASH_REPORTS = "sendCrashReports"
        const val KEY_USAGE_STATS = "sendUsageStats"
        const val KEY_EYE_KEEPS_PERCENTS = "eyeKeepsPercents"
        const val KEY_UNLOCK_REMINDERS = "unlockReminders"
        const val KEY_NFT_PICTURES = "nftPictures"
        const val KEY_HIDDEN_SECTIONS = "hiddenSections"
    }
}
