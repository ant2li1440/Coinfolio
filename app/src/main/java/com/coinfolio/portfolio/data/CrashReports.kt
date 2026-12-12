package com.coinfolio.portfolio.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Reports of the app's crashes, sent only once the user agrees in the settings («Отчёты о сбоях»). Until then the
 * manifest keeps Crashlytics from sending anything; it still writes a crash down on the phone, so what it wrote
 * without the user's agreement is deleted unsent.
 */
interface CrashReports {
    /**
     * At every start, the choice kept in the settings: Crashlytics keeps its own copy, told again so the two never
     * differ. While it is off, the crashes written down since the last start are deleted.
     */
    fun keep(on: Boolean)

    /** The user has just chosen: the crashes written down before are never sent, whatever the choice. */
    fun choose(on: Boolean)
}

/** Firebase Crashlytics, reached only when the app has started Firebase (it always has, outside some tests). */
class FirebaseCrashReports(private val context: Context) : CrashReports {
    override fun keep(on: Boolean) {
        val crashlytics = crashlytics() ?: return
        crashlytics.setCrashlyticsCollectionEnabled(on)
        if (!on) crashlytics.deleteUnsentReports()
    }

    override fun choose(on: Boolean) {
        val crashlytics = crashlytics() ?: return
        crashlytics.deleteUnsentReports()
        crashlytics.setCrashlyticsCollectionEnabled(on)
    }

    private fun crashlytics(): FirebaseCrashlytics? =
        if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseCrashlytics.getInstance()
}
