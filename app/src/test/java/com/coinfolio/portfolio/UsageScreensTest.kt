package com.coinfolio.portfolio

import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SaidUsageStats
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The real MainActivity tells the statistics of use the screen it draws, only once the user agrees. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class UsageScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<MainActivity>? = null

    @Before fun signedOut() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        AppContainer.of(app).replaceAuth(FakeAuthGateway())
        AppContainer.of(app).replaceGoogleAccounts(FakeGoogleAccounts())
        OfflineQuotes.install(app)
    }

    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun open() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    /** What the statistics of the running app were told, in turn. */
    private fun said() = (AppContainer.of(app).usageStats as SaidUsageStats).said

    @Test fun nothingIsToldWhileTheUserHasNotAgreed() {
        open()
        assertEquals(listOf("keep off"), said())
    }

    @Test fun theSignInPageIsToldOnceTheUserAgrees() {
        AppContainer.of(app).settings.setUsageStats(true)
        open()
        assertEquals(listOf("keep off", "choose on", "screen sign_in"), said())

        // Drawn again by a new activity: the same screen, told once.
        controller?.recreate()
        idle()
        assertEquals(listOf("keep off", "choose on", "screen sign_in"), said())
    }
}
