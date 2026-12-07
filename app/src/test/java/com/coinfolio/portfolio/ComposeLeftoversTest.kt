package com.coinfolio.portfolio

import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What one test leaves for Compose does not break the tests after it. A test that ends with work still queued on
 * the main thread (here: a change Compose has yet to apply, and an activity closed without running what that left)
 * loses it when Robolectric empties the queue for the next test. What Compose had posted there was its own main
 * dispatcher's turn: without it, that dispatcher would wait forever, every later change on screen would go unseen,
 * and every later test waiting for Compose would time out after a minute (as SyncLineLookTest and TodayCardLookTest
 * did in CI after SparklineTest). Nor does a window it leaves open stay open for the tests after it: the Compose view
 * in it would go on being told of every later change. Nor does a test that ran the clock far ahead make the next one
 * wait: Robolectric turns the clock back for each test, while Compose's main dispatcher keeps the Choreographer whose
 * last frame was drawn then, and would take each new frame as going back in time, asking for the next one a
 * millisecond on, until the clock had caught up. The tests run in the order of their names, in one sandbox.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ComposeLeftoversTest {
    /** A Compose view showing [text], as its [state], on the screen of a new activity. */
    private class Shown(text: String) {
        val activity: ComponentActivity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val state = mutableStateOf(text)
        val view = ComposeView(activity).apply { setContent { Text(state.value) } }

        init {
            activity.setContentView(view)
        }
    }

    private fun frames() = repeat(FRAMES) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS)) }

    private fun said(view: ComposeView) = UiNodes.texts(view).map { it.value }

    @Test fun a_aTestEndsWithWorkLeftForCompose() {
        val shown = Shown("first")
        frames()
        assertEquals(listOf("first"), said(shown.view))
        shown.state.value = "changed" // not yet applied when the test ends
        shown.activity.finish() // and the activity goes without its leftovers being run
        leftOpen = shown.view
    }

    @Test fun b_theNextTestStillSeesItsChangesOnScreen() {
        val shown = Shown("before")
        frames()
        assertEquals(listOf("before"), said(shown.view))
        shown.state.value = "after"
        frames()
        assertEquals("Compose applied the change", listOf("after"), said(shown.view))
    }

    @Test fun c_theWindowAnEarlierTestLeftOpenIsClosed() {
        assertFalse("the view of the first test is still on screen", leftOpen?.isAttachedToWindow ?: false)
    }

    @Test fun d_aTestDrawsAFrameFarAheadOnTheClock() {
        val shown = Shown("now")
        frames()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AHEAD_MS))
        shown.state.value = "later"
        frames()
        assertEquals(listOf("later"), said(shown.view))
    }

    @Test fun e_theNextTestDoesNotWaitForTheClockToCatchUp() {
        val start = SystemClock.uptimeMillis()
        val shown = Shown("before")
        shown.state.value = "after"
        frames()
        val ran = SystemClock.uptimeMillis() - start
        assertEquals(listOf("after"), said(shown.view))
        assertTrue("The clock ran $ran ms to draw the change", ran <= FRAMES * FRAME_MS + LEEWAY_MS)
    }

    private companion object {
        /** The view the first test left on screen, for the third one to look at. */
        var leftOpen: ComposeView? = null
        const val FRAMES = 10
        const val FRAME_MS = 20L
        const val AHEAD_MS = 10_000L
        const val LEEWAY_MS = 100L
    }
}
