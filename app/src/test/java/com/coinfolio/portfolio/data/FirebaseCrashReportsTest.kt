package com.coinfolio.portfolio.data

import android.content.pm.PackageManager
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Crashlytics as the app has it: off from the manifest, then as the user chose in the settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FirebaseCrashReportsTest {
    private val app = RuntimeEnvironment.getApplication()

    /** Until the user agrees, Crashlytics is kept off by the manifest, even before the app tells it anything. */
    @Test fun theManifestKeepsCrashlyticsOff() {
        val info = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA)
        assertEquals(false, info.metaData.get("firebase_crashlytics_collection_enabled"))
    }

    @Test fun crashlyticsIsTurnedOnAndOffAsTheUserChooses() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        val reports = FirebaseCrashReports(app)
        val crashlytics = FirebaseCrashlytics.getInstance()

        reports.choose(true)
        assertTrue(crashlytics.isCrashlyticsCollectionEnabled)
        reports.choose(false)
        assertFalse(crashlytics.isCrashlyticsCollectionEnabled)
        reports.keep(true)
        assertTrue(crashlytics.isCrashlyticsCollectionEnabled)
        reports.keep(false)
        assertFalse(crashlytics.isCrashlyticsCollectionEnabled)
    }
}
