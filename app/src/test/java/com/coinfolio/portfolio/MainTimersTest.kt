package com.coinfolio.portfolio

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The screen's timers keep the Handler's timing and order, and end with the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainTimersTest {
    private val timers = MainTimers(CoroutineScope(SupervisorJob()))
    private val ran = mutableListOf<String>()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun aTimerRunsWhenItsDelayHasPassedCountedFromTheCall() {
        timers.timer { ran += "timer" }.schedule(48)
        pass(47)
        assertEquals(emptyList<String>(), ran)
        pass(1)
        assertEquals(listOf("timer"), ran)
    }

    @Test fun schedulingAgainReplacesTheRunStillWaiting() {
        val timer = timers.timer { ran += "timer" }
        timer.schedule(16)
        pass(10)
        timer.schedule(16)
        pass(15)
        assertEquals("The second call restarted the wait", emptyList<String>(), ran)
        pass(1)
        pass(1000)
        assertEquals(listOf("timer"), ran)
    }

    @Test fun aCancelledTimerDoesNotRunAndCanBeScheduledAgain() {
        val timer = timers.timer { ran += "timer" }
        timer.schedule(16)
        timer.cancel()
        pass(1000)
        assertEquals(emptyList<String>(), ran)
        timer.schedule(16)
        pass(16)
        assertEquals(listOf("timer"), ran)
    }

    @Test fun postedWorkAndAZeroDelayKeepTheirPlaceInTheQueue() {
        val handler = Handler(Looper.getMainLooper())
        handler.post { ran += "before" }
        timers.post { ran += "post" }
        timers.timer { ran += "zero" }.schedule(0)
        handler.post { ran += "after" }
        assertEquals("Nothing runs during the call", emptyList<String>(), ran)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("before", "post", "zero", "after"), ran)
    }

    @Test fun cancelAllDropsWhatWaitsAndLaterWorkStillRuns() {
        timers.timer { ran += "timer" }.schedule(16)
        timers.post { ran += "post" }
        timers.cancelAll()
        pass(1000)
        assertEquals(emptyList<String>(), ran)
        timers.post { ran += "later" }
        pass(1)
        assertEquals(listOf("later"), ran)
    }

    @Test fun laterRunsEveryActionItIsGivenWithoutReplacingAny() {
        timers.later(16) { ran += "first" }
        timers.later(16) { ran += "second" }
        pass(15)
        assertEquals(emptyList<String>(), ran)
        pass(1)
        assertEquals(listOf("first", "second"), ran)
    }

    @Test fun closeDropsWhatWaitsAndEverythingAskedForLater() {
        timers.later(16) { ran += "waiting" }
        timers.close()
        timers.post { ran += "posted after close" }
        timers.cancelAll()
        timers.timer { ran += "timer after close" }.schedule(16)
        pass(1000)
        assertEquals(emptyList<String>(), ran)
    }

    @Test fun closingTheScreenDropsWhatWaits() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val screen = MainTimers(controller.get())
        screen.timer { ran += "timer" }.schedule(100)
        screen.post { ran += "post" }
        controller.pause().stop().destroy()
        pass(1000)
        assertEquals(emptyList<String>(), ran)
    }

    @Test fun aFailureReachesTheMainThreadAsFromAHandler() {
        timers.timer { throw IllegalStateException("broken") }.schedule(16)
        val failure = assertThrows(IllegalStateException::class.java) { pass(16) }
        assertEquals("broken", failure.message)
    }
}
