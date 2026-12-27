package com.coinfolio.portfolio

import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.ui.analytics.AnalyticsTabs
import com.coinfolio.portfolio.ui.analytics.AnalyticsViewModel
import com.google.firebase.FirebaseApp
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * The bottom tabs that scroll on a short phone, «Аналитика» and «Настройки», come back where they were scrolled to:
 * after another tab, and when the activity is made again (the phone turned). Written while both pages were columns of
 * Views, so a page can be drawn another way (as one Compose view) and shown to keep its place the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h480dp-xxhdpi")
class TabPlaceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** A text on the page and where its top line is on screen. */
    private data class Place(val text: String, val top: Int)

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
    }

    /** The activity goes and what it left scheduled runs (see PageLookTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    /** Opens [section] as the navigation does and lets what it started settle; the window it is drawn in. */
    private fun show(section: String): View {
        fixture.set("selectedCoinId", null)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedSection", section)
        fixture.invoke("render")
        settle()
        return fixture.activity.window.decorView
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * A text met once on the page, whole on screen in the middle of the window (so nothing cuts it off, whatever
     * draws the page), and where it is.
     */
    private fun middle(root: View): Place {
        val texts = UiNodes.texts(root)
        val once = texts.groupingBy { it.value }.eachCount().filterValues { it == 1 }.keys
        val shown = texts.firstOrNull {
            it.value in once && it.bounds.height() > 0 && it.bounds.top > root.height * MIDDLE_FROM &&
                it.bounds.bottom < root.height * MIDDLE_TO
        }
        assertNotNull("A text in the middle of the window", shown)
        return Place(shown!!.value, shown.bounds.top)
    }

    /** Where [text] is on screen now: its top line. */
    private fun where(root: View, text: String): Int {
        val shown = UiNodes.texts(root).firstOrNull { it.value == text }
        assertNotNull("«$text» is on the page", shown)
        return shown!!.bounds.top
    }

    /**
     * A finger drags the page up by [distance] pixels and stops before it lets go, so the page does not fling on: the
     * page moves as a drag moves it, whatever draws it (as PageLookTest drags).
     */
    private fun drag(root: View, distance: Int) {
        val x = root.width / 2f
        val from = root.height * START_PART
        val down = SystemClock.uptimeMillis()
        var time = down
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from)
        for (step in 1..DRAG_STEPS) {
            time += FRAME_MS
            send(MotionEvent.ACTION_MOVE, from - distance * step / DRAG_STEPS.toFloat())
        }
        time += HOLD_MS
        send(MotionEvent.ACTION_MOVE, from - distance)
        send(MotionEvent.ACTION_UP, from - distance)
        settle()
    }

    /** «Аналитика» on its tab of the coins, which is long enough to scroll on this window. */
    private fun onLongTab() {
        ViewModelProvider(fixture.activity)[AnalyticsViewModel::class.java].tab = AnalyticsTabs.COINS
    }

    /** [tab] dragged up: a text in the middle of the window, and where it is then. */
    private fun scrolled(tab: String): Place {
        onLongTab()
        var root = show(tab)
        val before = middle(root)
        drag(root, DRAG_PX)
        root = fixture.activity.window.decorView
        val moved = where(root, before.text)
        assertTrue("$tab: the drag moved the page up (from ${before.top} to $moved)", moved < before.top)
        return middle(root)
    }

    @Test fun aTabComesBackWhereItWasAfterAnotherTab() {
        for (tab in TABS) {
            val place = scrolled(tab)
            show("portfolio")
            val root = show(tab)
            assertEquals("$tab: «${place.text}» where it was", place.top, where(root, place.text))
        }
    }

    @Test fun aTabComesBackWhereItWasWhenTheActivityIsMadeAgain() {
        for (tab in TABS) {
            val place = scrolled(tab)
            val state = Bundle()
            controller!!.saveInstanceState(state)
            controller!!.pause().stop().destroy()
            controller = Robolectric.buildActivity(MainActivity::class.java).setup(state)
            fixture.activity = controller!!.get()
            fixture.seed()
            // The fixture's account comes without the account switch, which keeps restored places only for the
            // account they were saved for and opens the restored tab: the saved state is read again once the
            // fixture's account is in, and the tab is opened.
            (fixture.get("saved") as SavedScreen).restore(state)
            // No account is signed in here, so the screen made again began signed out, and that put «Аналитика»
            // back on its first tab. A signed-in account's tab is kept (AnalyticsKeptTest); here it is the place.
            onLongTab()
            val root = show(tab)
            assertEquals("$tab: «${place.text}» where it was", place.top, where(root, place.text))
        }
    }

    private companion object {
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        /** The tabs that scroll on this window: 480 dp high, with the bottom bar under the page. */
        val TABS = listOf("settings", "analytics")

        /** The part of the window a text is taken from: between 35% and 60% of its height. */
        const val MIDDLE_FROM = 0.35f
        const val MIDDLE_TO = 0.6f

        /** The drag: from three quarters down the window, up by 300 pixels in 30 moves a frame apart, held 300 ms. */
        const val START_PART = 0.75f
        const val DRAG_PX = 300
        const val DRAG_STEPS = 30
        const val FRAME_MS = 16L
        const val HOLD_MS = 300L
    }
}
