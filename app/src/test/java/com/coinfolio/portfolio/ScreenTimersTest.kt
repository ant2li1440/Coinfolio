package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The screen's own timers, seen from outside: a burst of ledger snapshots ends in one redraw,
 * a fixed pause after the last, and a redraw still waiting for the old account is dropped when
 * another one opens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScreenTimersTest {
    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(false)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
        fixture.invoke("render")
        quiet()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /**
     * Waits until the screen is quiet. What the first drawing started off the main thread (prices asked of
     * the network, local files) ends in real time and may ask for a redraw a little later: on a slow machine,
     * in the middle of a test's own timers. Quiet is [QUIET_ROUNDS] rounds in a row without a redraw, each a
     * real pause for those threads and [LONG_AFTER] on the test's clock.
     */
    private fun quiet() {
        var shown = drawn()
        var still = 0
        var rounds = 0
        while (still < QUIET_ROUNDS) {
            assertTrue("The screen became quiet", rounds++ < MAX_ROUNDS)
            Thread.sleep(REAL_PAUSE_MS)
            pass(LONG_AFTER)
            if (drawn() === shown) still++ else shown = drawn().also { still = 0 }
        }
    }

    /**
     * What is on screen now: every redraw draws a new page, a Compose page (a long portfolio's list) or the sign-in
     * page's Views in the content column.
     */
    private fun drawn(): View? = fixture.get("column") as View?
        ?: (fixture.get("rowsList") as RowsList?)?.view()
        ?: (fixture.get("content") as ViewGroup).getChildAt(0)

    /** A ledger snapshot with new records, as Firestore delivers it. */
    private fun snapshot() {
        fixture.invoke("onLedgerSnapshot", arrayOf<Class<*>>(Boolean::class.java, Boolean::class.java), true, true)
    }

    @Test fun aBurstOfLedgerSnapshotsEndsInOneRedraw() {
        val before = drawn()
        snapshot()
        pass(LEDGER_PAUSE - 6)
        snapshot()
        // Millisecond by millisecond, so a failure says when the screen was drawn again.
        for (ms in 1 until LEDGER_PAUSE + RenderQueue.MERGE_MS) {
            pass(1)
            assertSame("The ledger pause, then the redraw pause, both after the last snapshot: redrawn $ms ms after",
                before, drawn())
        }
        pass(1)
        val after = drawn()
        assertNotSame(before, after)
        pass(LONG_AFTER)
        assertSame("One redraw for the whole burst", after, drawn())
    }

    @Test fun aRedrawWaitingForTheOldAccountIsDroppedWhenAnotherOpens() {
        snapshot()
        fixture.activity.switcher.switchAccount(null as FirebaseUser?)
        val signedOut = drawn()
        pass(LONG_AFTER)
        assertSame(signedOut, drawn())
    }

    private companion object {
        /** LedgerEvents waits this long after the last snapshot of a burst. */
        const val LEDGER_PAUSE = 16L
        const val LONG_AFTER = 1000L

        /** The screen is quiet after this many rounds in a row without a redraw, waited for at most [MAX_ROUNDS]. */
        const val QUIET_ROUNDS = 3
        const val MAX_ROUNDS = 30
        const val REAL_PAUSE_MS = 50L
    }
}
