package com.coinfolio.portfolio

import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.PageView
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

/**
 * In the real MainActivity the navigation graph follows the app: each page drawn puts the graph's back stack where it
 * is, and Back goes the app's way, the graph's stack after it, out of the app from the home page. Back is pressed as
 * Android presses it, through the screen's dispatcher, which knows before the gesture whether the app takes it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PageNavBackTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        idle()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The routes of the graph's back stack, the page drawn last. */
    private fun graph() = (fixture.get("pageView") as PageView).nav.stack

    private fun back() = fixture.activity.onBackPressedDispatcher.onBackPressed()

    /** Whether the app takes Back: told to Android before the gesture, so the system can show where it leads. */
    private fun takesBack() = fixture.activity.onBackPressedDispatcher.hasEnabledCallbacks()

    @Test fun theSignInPageIsAloneInTheGraph() {
        assertEquals(listOf("signin"), graph())
        assertFalse("Back from the sign-in page leaves the app", takesBack())
    }

    @Test fun backGoesTheAppsWayAndTheGraphFollows() {
        fixture.seed()
        fixture.invoke("render")
        idle()
        assertEquals(listOf("portfolio"), graph())
        assertFalse("Back from the home page is Android's: the system shows the app leaving", takesBack())
        fixture.invoke("openAsset", arrayOf(String::class.java), "bitcoin")
        idle()
        assertEquals(listOf("portfolio", "coin/bitcoin"), graph())
        assertTrue("Back from a coin's page is the app's", takesBack())
        back()
        idle()
        assertTrue("Back from a coin's page leads home", fixture.activity.nav.home())
        assertEquals(listOf("portfolio"), graph())
        assertFalse(takesBack())
        assertFalse(fixture.activity.isFinishing)
        back()
        assertTrue("Back from the home page leaves the app", fixture.activity.isFinishing)
    }
}
