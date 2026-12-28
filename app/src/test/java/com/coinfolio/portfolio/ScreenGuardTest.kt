package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Bundle
import android.os.Looper
import android.view.Window
import android.view.WindowManager
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.coinfolio.portfolio.data.Exchanges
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

/**
 * Pictures of the app's screens in the real MainActivity: allowed until its owner forbids them on «Безопасность», then
 * forbidden on the app's screen and every window over it, also after the app is started again; a window with an
 * exchange's key is in no picture at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenGuardTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var main: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        open()
    }

    private fun open() {
        main = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = main.get()
        fixture.seed()
    }

    @After fun stop() {
        main.close()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun show(section: String) {
        fixture.set("selectedSection", section)
        fixture.invoke("render")
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun Window.secure() = attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    /** The window over the app's screen. */
    private fun over(): Dialog = main.get().dialogs().accountDialogs.last { it.isShowing }

    /** Opens the account's window from the settings. */
    private fun account(): Dialog {
        show("settings")
        compose.onNodeWithTag("settings.account").performClick()
        idle()
        return over()
    }

    @Test fun picturesAreForbiddenEverywhereOnceChosen() {
        assertFalse(main.get().window.secure())
        val before = account()
        assertFalse(before.window!!.secure())
        before.dismiss()
        show("security")
        compose.onNodeWithText(SWITCH).assertIsOff().performClick()
        idle()
        compose.onNodeWithText(SWITCH).assertIsOn()
        assertTrue(main.get().window.secure())
        assertTrue(account().window!!.secure())
        stop()
        open()
        assertTrue("The app started again", main.get().window.secure())
        show("security")
        compose.onNodeWithText(SWITCH).assertIsOn().performClick()
        idle()
        assertFalse(main.get().window.secure())
    }

    @Test fun theWindowOfAnExchangesKeyIsInNoPicture() {
        main.get().pages.exchanges().reopen(Bundle().apply { putString("exchange", Exchanges.KRAKEN) })
        idle()
        assertTrue(over().window!!.secure())
        assertFalse("The app's screen itself may be in one", main.get().window.secure())
    }

    @Test fun amountsOutsideAreHiddenByTheirSwitch() {
        show("security")
        compose.onNodeWithText(OUTSIDE).performScrollTo().assertIsOff().performClick()
        idle()
        compose.onNodeWithText(OUTSIDE).assertIsOn()
        assertEquals(true, app.getSharedPreferences("MainActivity", 0).getBoolean("amountsHiddenOutside", false))
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SWITCH = "Запретить снимки экрана"
        const val OUTSIDE = "Скрывать суммы вне приложения"
    }
}
