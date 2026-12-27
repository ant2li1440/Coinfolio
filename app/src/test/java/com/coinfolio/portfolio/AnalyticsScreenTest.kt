package com.coinfolio.portfolio

import android.os.Looper
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** The analytics tab inside the real MainActivity: taps change the view model's choices. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class AnalyticsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.set("selectedSection", "analytics")
        fixture.invoke("render")
        idle()
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun model() = ViewModelProvider(fixture.activity).get(AnalyticsViewModel::class.java)

    @Test fun screenShowsTheLedgerTotals() {
        val data = model().data
        assertNotNull(data)
        // Fixture: 0.4496 BTC·68 400 + 4.5 ETH·3 140 + 45 SOL·152 + 540 TON·4.85 + 150 LINK·18.7.
        assertEquals(57146.64, data!!.value!!, 0.005)
    }

    @Test fun tapsChangeTheChoices() {
        compose.onNodeWithContentDescription("Лучшая и худшая монета", substring = true).performClick()
        idle()
        assertEquals(true, model().extremesInMoney)
        // Each choice is on its tab; «Вложено» is a choice of the allocation's there.
        compose.onNodeWithContentDescription("Состав").performClick()
        idle()
        compose.onAllNodes(hasContentDescription("Вложено") and hasClickAction()).onFirst().performScrollTo()
            .performClick()
        idle()
        assertEquals(true, model().investedMode)
        compose.onNodeWithContentDescription("Монеты").performClick()
        idle()
        // Under the screen's edge on the page: scrolled to first, as a finger would.
        compose.onNodeWithContentDescription("По убыванию").performScrollTo().performClick()
        idle()
        assertEquals(true, model().sortAscending)
    }

    @Test fun choicesOutliveARebuildOfTheTab() {
        model().sort = 2
        model().contributionPercent = true
        fixture.set("selectedSection", "portfolio")
        fixture.invoke("render")
        fixture.set("selectedSection", "analytics")
        fixture.invoke("render")
        idle()
        assertEquals(2, model().sort)
        assertEquals(true, model().contributionPercent)
    }
}
