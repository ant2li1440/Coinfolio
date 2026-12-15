package com.coinfolio.portfolio.data

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Statistics of the app's use, sent to Google Analytics for Firebase only once the user agrees («Статистика
 * использования»). Until then the manifest keeps Analytics from collecting anything; it never collects the
 * advertising ID. What the app sends names a screen or a step, never an amount, a coin, a portfolio or an address.
 */
interface UsageStats {
    /** At every start, the choice kept in the settings: Analytics keeps its own copy, told again so both agree. */
    fun keep(on: Boolean)

    /** The user has just chosen; turned off, what Analytics kept on the phone and its install ID are reset. */
    fun choose(on: Boolean)

    /** A screen came into view: its [name] («portfolio», «coin», «settings», …). */
    fun screen(name: String)

    /** Something happened: its [name] and [params], each a name of a step, never the user's data. */
    fun event(name: String, params: Map<String, String>)
}

/** Google Analytics for Firebase, reached only when the app has started Firebase (it always has, outside tests). */
class FirebaseUsageStats(private val context: Context) : UsageStats {
    override fun keep(on: Boolean) {
        analytics()?.setAnalyticsCollectionEnabled(on)
    }

    override fun choose(on: Boolean) {
        val analytics = analytics() ?: return
        analytics.setAnalyticsCollectionEnabled(on)
        if (!on) analytics.resetAnalyticsData()
    }

    override fun screen(name: String) {
        val params = Bundle()
        params.putString(FirebaseAnalytics.Param.SCREEN_NAME, name)
        params.putString(FirebaseAnalytics.Param.SCREEN_CLASS, name)
        analytics()?.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, params)
    }

    override fun event(name: String, params: Map<String, String>) {
        val bundle = Bundle()
        for ((key, value) in params) bundle.putString(key, value)
        analytics()?.logEvent(name, bundle)
    }

    private fun analytics(): FirebaseAnalytics? =
        if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseAnalytics.getInstance(context)
}

/**
 * What the app tells [stats] about its use, only while the user agrees ([on] asks each time); a screen drawn again
 * while it is on display is told once.
 */
class UsageLog(private val stats: () -> UsageStats, private val on: () -> Boolean) {
    private var lastScreen: String? = null

    /** The screen [name] is on display. */
    fun screen(name: String) {
        if (!on() || name == lastScreen) return
        lastScreen = name
        stats().screen(name)
    }

    /** Something happened: its [name] and the [params] that say where. */
    @JvmOverloads
    fun event(name: String, params: Map<String, String> = emptyMap()) {
        if (on()) stats().event(name, params)
    }
}
