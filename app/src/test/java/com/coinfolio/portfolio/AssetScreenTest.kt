package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.ui.asset.AssetTab
import com.coinfolio.portfolio.ui.asset.AssetViewModel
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

/** A coin's page inside the real MainActivity: Compose figures, the operations tab and its ledger. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class AssetScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.invoke("openAsset", arrayOf<Class<*>>(String::class.java), "bitcoin")
        idle()
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun model() = ViewModelProvider(fixture.activity).get(AssetViewModel::class.java)

    @Test fun overviewShowsTheCoinsFigures() {
        compose.onNodeWithText("0,4496").assertExists()                 // quantity without the ticker
        // Average buy price and break-even differ by less than 10%: one figure.
        compose.onNodeWithText("СРЕДНЯЯ ЦЕНА ПОКУПКИ").assertExists()
        compose.onNodeWithText("БЕЗУБЫТОЧНОСТЬ").assertDoesNotExist()
    }

    @Test fun operationsTabListsTheLedgerAndOpensALine() {
        model().tab = AssetTab.OPERATIONS
        fixture.invoke("render")
        idle()
        compose.onNodeWithText("КУПЛЕНО").assertExists()
        val first = model().state.value.ledger.first()
        compose.onNodeWithTag("ledger." + first.key).performClick()
        idle()
        @Suppress("UNCHECKED_CAST")
        val dialogs = fixture.get("accountDialogs") as List<Dialog>
        assertNotNull("line actions", dialogs.lastOrNull { it.isShowing })
    }

    @Test fun anotherCoinOpensOnOverview() {
        model().tab = AssetTab.OPERATIONS
        fixture.invoke("openAsset", arrayOf<Class<*>>(String::class.java), "ethereum")
        idle()
        assertEquals(AssetTab.OVERVIEW, model().tab)
    }
}
