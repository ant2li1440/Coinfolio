package com.coinfolio.portfolio

import android.os.Looper
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.sync.SyncLine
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
 * The sync line under a page as the sync tells it what to show: a line whose page is gone (its activity closed)
 * takes the news without leaving Compose with a change nobody applies, and a line put back on screen shows the
 * latest news it was told while it was off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SyncLineTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** The app on «Биржи» while saving, so the page has its sync line. */
    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(false)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
        fixture.set("pendingWrites", true)
        fixture.set("selectedSection", "exchanges")
        fixture.invoke("render")
        settle()
    }

    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MS))
        compose.waitForIdle()
    }

    private fun line() = fixture.get("cloudStatus") as SyncLine

    /** The texts of the line on screen. */
    private fun shown(line: SyncLine) = UiNodes.texts(line.view).map { it.value }

    @Test fun aLineWhosePageIsGoneLeavesNoChangePending() {
        val line = line()
        assertEquals(listOf("◷ Сохраняем…"), shown(line))
        controller!!.pause().stop().destroy()
        controller = null
        shadowOf(Looper.getMainLooper()).idle()
        line.show("✓ Синхронизировано", 0)
        // A change pending here is never applied, and the next Compose test would wait for it for a minute.
        assertFalse("A change of the global snapshot is left pending", Snapshot.current.hasPendingChanges())
    }

    @Test fun aLinePutBackOnScreenShowsWhatItWasToldWhileOff() {
        val line = line()
        val column = line.view.parent as LinearLayout
        val at = column.indexOfChild(line.view)
        column.removeView(line.view)
        settle()
        line.show("✓ Синхронизировано", 0)
        column.addView(line.view, at)
        settle()
        assertEquals(listOf("✓ Синхронизировано"), shown(line))
    }

    /**
     * A page drawn again keeps where it was scrolled before its first frame, so the line must already say what it
     * says, as tall as it stays, in that frame (a TextView did; Compose shows a change only from the next frame).
     */
    @Test fun aPageDrawnAgainShowsItsLineFromTheFirstFrame() {
        val tree = fixture.activity.window.decorView.viewTreeObserver
        var first: List<String>? = null
        tree.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                tree.removeOnPreDrawListener(this)
                // The page drawn again is in a column of its own.
                first = UiNodes.texts(fixture.get("content") as LinearLayout).map { it.value }
                return true
            }
        })
        fixture.invoke("render")
        settle()
        assertTrue(first.toString(), first!!.contains("◷ Сохраняем…"))
    }

    private companion object {
        const val SETTLE_MS = 2000L
        const val DRAIN_MS = 500L
    }
}
