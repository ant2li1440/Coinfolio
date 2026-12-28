package com.coinfolio.portfolio

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.SettingsRepository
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

/** «Разделы» in the real MainActivity with the fixture's portfolio: the ways there and back, and what it changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class SectionsInAppTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val settings get() = AppContainer.of(app).settings
    private val nav get() = controller.get().nav

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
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
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        compose.waitForIdleIfShown()
    }

    private fun back() {
        controller.get().onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun tapText(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        idle()
    }

    private fun turn(section: String) {
        compose.onNodeWithContentDescription("$section: показывать на главной").performScrollTo().performClick()
        idle()
    }

    private fun texts() = UiNodes.texts(controller.get().window.decorView).map { it.value }

    /** The other assets have a row on the home page: it says what they come to. */
    private fun othersOnHome() = "Другие активы" in texts()

    @Test fun aSectionTakenOffTheHomePageIsStillOpenedAndCounted() {
        assertTrue(othersOnHome())
        val worth = texts().filter { it.startsWith("$") }
        tapText("Все разделы")
        assertEquals("sections", nav.route())
        val listed = listOf("Другие активы", "Стейкинг", "NFT", "Разлоки токенов")
        assertEquals(listed, texts().filter { it in listed })
        assertEquals(listed.size, texts().count { it == "Показывать на главной" })
        turn("Другие активы")
        assertEquals(setOf(HomeSection.OTHER), settings.hiddenSections())
        back()
        assertTrue(nav.home())
        assertFalse(othersOnHome())
        assertTrue("The portfolio's value is the same", texts().first { it.startsWith("$") } == worth.first())

        tapText("Все разделы")
        tapText("Другие активы")
        assertEquals("other", nav.route())
        back()
        assertEquals("sections", nav.route())
        turn("Другие активы")
        back()
        assertTrue(othersOnHome())
        assertEquals(emptySet<HomeSection>(), settings.hiddenSections())
    }

    @Test fun theSettingsLeadThereAndTellHowManyAreHidden() {
        settings.showSection(HomeSection.STAKING, false)
        settings.showSection(HomeSection.UNLOCKS, false)
        fixture.set("selectedSection", "settings")
        fixture.invoke("render")
        idle()
        assertTrue(texts().toString(), "Скрыто: 2" in texts())
        compose.onNodeWithTag("settings.sections").performScrollTo().performClick()
        idle()
        assertEquals("sections", nav.route())
        turn("Стейкинг")
        turn("Разлоки токенов")
        back()
        assertEquals("settings", nav.route())
        assertTrue(texts().toString(), "Показаны все" in texts())
    }

    @Test fun aSectionThatIsNoMoreIsForgotten() {
        val device = app.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE)
        device.edit().putStringSet(SettingsRepository.KEY_HIDDEN_SECTIONS, setOf("nfts", "gone")).commit()
        assertEquals(setOf(HomeSection.NFT), settings.hiddenSections())
        assertEquals(1, settings.snapshot().hiddenSections)
    }

    private companion object {
        const val DRAIN_MS = 500L
    }
}
