package com.coinfolio.portfolio

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import java.time.Duration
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

/** «Разлоки токенов» in the real MainActivity with the fixture's portfolio: the way there, back, and to the source. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class UnlocksInAppTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val unlocks by lazy { UnlockFixture(app) }
    private val nav get() = controller.get().nav

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        unlocks.coin = HELD
        unlocks.install()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.invoke("render")
        idle()
    }

    @After fun stop() {
        controller.get().dialogs().dismissAll()
        controller.pause().stop().destroy()
        idle()
        unlocks.forget()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        compose.waitForIdleIfShown()
    }

    private fun tap(said: String) {
        compose.onNodeWithContentDescription(said, substring = true).performScrollTo().performClick()
        idle()
    }

    private fun back() {
        controller.get().onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun texts() = UiNodes.texts(controller.get().window.decorView).map { it.value }

    @Test fun theHomePageLeadsToTheCalendarAndBack() {
        assertEquals("Drawing the row asks nobody", emptyList<Any>(), unlocks.asked)
        tap("Разлоки токенов: ")
        assertEquals("unlocks", nav.route())
        assertTrue(texts().toString(), "Мои монеты" in texts() && "Напоминать накануне" in texts())
        assertEquals(1, unlocks.asked.count { it == "site" })
        compose.onNodeWithContentDescription("Все").performClick()
        idle()
        tap("Celestia, ")
        assertEquals("unlock", nav.route())
        assertTrue(texts().toString(), "Celestia · TIA" in texts())
        compose.onNodeWithText("Открыть страницу проекта").performScrollTo().performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://docs.example.com/tia", opened.dataString)
        back()
        assertEquals("unlocks", nav.route())
        assertTrue("What was chosen is kept", "Celestia" in texts())
        back()
        assertTrue(nav.home())
    }

    @Test fun theCoinsPageLeadsToItsScheduleAndBack() {
        controller.get().go.openAsset(HELD)
        idle()
        tap("Разлоки токенов: ")
        assertEquals("unlock", nav.route())
        back()
        assertEquals("coin/$HELD", nav.route())
        controller.get().go.openAsset(OTHER)
        idle()
        assertFalse("Not in the calendar", texts().any { it == "Разлоки токенов" })
    }

    private companion object {
        const val HELD = "ethereum"
        const val OTHER = "bitcoin"
        const val DRAIN_MS = 500L
    }
}
