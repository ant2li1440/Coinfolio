package com.coinfolio.portfolio

import android.app.KeyguardManager
import android.appwidget.AppWidgetManager
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.ScreenPrivacy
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
 * The widget on the home screen and the eye that hides every amount, in the real MainActivity with the fixture's
 * portfolio: the widget shows the portfolio's value once the home page has valued it; the eye, tapped on any page,
 * hides the widget's value and the amount of its 24-hour move at once (the move in percent stays, as in the hidden
 * daily summary), and shows them again. Signed out, the widget only asks to sign in, eye or not.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WidgetPrivacyTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app = RuntimeEnvironment.getApplication()
    private val widgets get() = shadowOf(AppWidgetManager.getInstance(app))

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Draws the page [section] (the home page is «portfolio»), with no coin opened. */
    private fun show(section: String) {
        fixture.set("selectedCoinId", null)
        fixture.set("selectedSection", section)
        fixture.invoke("render")
        settle()
    }

    /** Taps the eye said as [said] on the page on screen. */
    private fun tapEye(said: String) {
        val eye = UiNodes.all(fixture.activity.window.decorView).firstOrNull { it.description == said }
        assertTrue("«$said» is on the page", eye?.click() == true)
        settle()
    }

    private fun placeAWidget() = widgets.createWidget(PortfolioWidget::class.java, R.layout.widget_portfolio)

    /** The text the widget [id] shows now in its view [view]. */
    private fun text(id: Int, view: Int) = widgets.getViewFor(id).findViewById<TextView>(view).text.toString()

    @Test fun theEyeOnAnotherPageHidesTheWidgetsAmountsAtOnceAndShowsThemAgain() {
        val widget = placeAWidget()
        show("portfolio")
        val value = text(widget, R.id.widget_value)
        val move = text(widget, R.id.widget_change)
        assertTrue("Valued by the home page: $value", value.startsWith("$"))
        assertTrue("The move's amount: $move", move.contains("$"))
        show("settings")
        tapEye("Скрыть все суммы")
        assertEquals("••••••", text(widget, R.id.widget_value))
        val hidden = text(widget, R.id.widget_change)
        assertFalse("No amount in the move: $hidden", hidden.contains("$"))
        assertTrue("Its percent stays: $hidden", hidden.contains("%"))
        show("portfolio")
        assertEquals("Still hidden once the home page is drawn", "••••••", text(widget, R.id.widget_value))
        show("analytics")
        tapEye("Показать все суммы")
        assertEquals(value, text(widget, R.id.widget_value))
        assertEquals(move, text(widget, R.id.widget_change))
    }

    /** With the lock of the app on, the widget keeps the amounts to itself until chosen otherwise on «Безопасность». */
    @Test fun theLockHidesTheWidgetsAmountsUntilChosenOtherwise() {
        val widget = placeAWidget()
        show("portfolio")
        val value = text(widget, R.id.widget_value)
        assertTrue("Valued by the home page: $value", value.startsWith("$"))
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        AppContainer.of(app).appLock.choose(true)
        PortfolioWidget.updateAll(app)
        assertEquals("••••••", text(widget, R.id.widget_value))
        val move = text(widget, R.id.widget_change)
        assertTrue("Only the percent of the move: $move", move.contains("%") && !move.contains("$"))
        ScreenPrivacy.of(app).hidesOutside = false
        PortfolioWidget.updateAll(app)
        assertEquals(value, text(widget, R.id.widget_value))
    }

    @Test fun signedOutTheWidgetAsksToSignInEyeOrNot() {
        val widget = placeAWidget()
        DailySummary.clear(app)
        DailySummary.setHidden(app, true)
        assertFalse("No holdings made up", app.getSharedPreferences(PREFS, 0).contains("snapshot"))
        assertEquals("Откройте Coinfolio и войдите", text(widget, R.id.widget_change))
        assertEquals("No value", "—", text(widget, R.id.widget_value))
        assertEquals(View.GONE, widgets.getViewFor(widget).findViewById<View>(R.id.widget_updated).visibility)
    }

    private companion object {
        const val DRAIN_MS = 500L
        const val SETTLE_STEPS = 4
        const val STEP_MS = 250L
        const val PREFS = "coinfolio_summary_v1"
    }
}
