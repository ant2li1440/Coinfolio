package com.coinfolio.portfolio.data

import android.content.pm.PackageManager
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Google Analytics for Firebase as the app has it: off from the manifest, with no advertising ID ever. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FirebaseUsageStatsTest {
    private val app = RuntimeEnvironment.getApplication()

    /** Nothing is collected until the user agrees; then no advertising ID, Android ID, ad signals or own screens. */
    @Test fun theManifestKeepsAnalyticsOffAndWithoutAdvertising() {
        val meta = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA).metaData
        val off = listOf(
            "firebase_analytics_collection_enabled",
            "google_analytics_adid_collection_enabled",
            "google_analytics_ssaid_collection_enabled",
            "google_analytics_default_allow_ad_personalization_signals",
            "google_analytics_automatic_screen_reporting_enabled",
        )
        assertEquals(off.map { false }, off.map { meta.get(it) })
    }

    @Test fun theAppDoesNotAskForTheAdvertisingId() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toList()
        val advertising = asked.filter { "AD_ID" in it || "ADSERVICES" in it }
        assertEquals(emptyList<String>(), advertising)
    }

    /** Told what the app tells it, Analytics takes it without failing, before and after Firebase has started. */
    @Test fun analyticsTakesTheChoiceScreensAndEvents() {
        val stats = FirebaseUsageStats(app)
        if (FirebaseApp.getApps(app).isEmpty()) {
            stats.keep(false)
            stats.screen("portfolio")
            FirebaseApp.initializeApp(app)
        }
        stats.keep(false)
        stats.choose(true)
        stats.screen("settings")
        stats.event("purchase_form", mapOf("step" to "price"))
        stats.choose(false)
    }
}
