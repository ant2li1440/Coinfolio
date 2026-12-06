package com.coinfolio.portfolio

import android.os.Looper
import android.view.MotionEvent
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Background rebuilds are merged and never happen under a finger; a waiting one follows the click. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RenderQueueTest {
    private var renders = 0
    private val queue = RenderQueue(MainTimers(CoroutineScope(SupervisorJob()))) { renders++ }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun finger(action: Int) {
        queue.beforeTouch(action)
        queue.afterTouch(action)
    }

    @Test fun aBurstOfRequestsMakesOneRebuildAfterAShortPause() {
        queue.request()
        pass(RenderQueue.MERGE_MS - 10)
        queue.request()
        queue.request()
        pass(RenderQueue.MERGE_MS - 1)
        assertEquals("Each request restarts the pause", 0, renders)
        pass(1)
        assertEquals(1, renders)
        pass(500)
        assertEquals(1, renders)
    }

    @Test fun aRequestUnderTheFingerWaitsForTheClickToBeDelivered() {
        queue.beforeTouch(MotionEvent.ACTION_DOWN)
        assertTrue(queue.touching())
        queue.request()
        pass(1000)
        assertEquals(0, renders)
        queue.beforeTouch(MotionEvent.ACTION_UP)
        assertTrue("Still down while the views handle the lift", queue.touching())
        queue.afterTouch(MotionEvent.ACTION_UP)
        assertFalse(queue.touching())
        pass(RenderQueue.AFTER_TOUCH_MS - 1)
        assertEquals(0, renders)
        pass(1)
        assertEquals(1, renders)
    }

    @Test fun aRebuildDueWhenTheFingerLandsWaitsAndACancelReleasesIt() {
        queue.request()
        queue.beforeTouch(MotionEvent.ACTION_DOWN)
        pass(RenderQueue.MERGE_MS)
        assertEquals("The finger landed before the pause ended", 0, renders)
        finger(MotionEvent.ACTION_CANCEL)
        pass(RenderQueue.AFTER_TOUCH_MS)
        assertEquals(1, renders)
    }

    @Test fun movesAndATouchWithNothingWaitingChangeNothing() {
        finger(MotionEvent.ACTION_DOWN)
        finger(MotionEvent.ACTION_MOVE)
        assertTrue(queue.touching())
        finger(MotionEvent.ACTION_UP)
        pass(1000)
        assertEquals(0, renders)
        queue.request()
        pass(RenderQueue.MERGE_MS)
        assertEquals(1, renders)
    }

    @Test fun aroundMarksTheFingerWhileTheViewsHandleTheEvent() {
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        val up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, 0f, 0f, 0)
        var seenTouching = false
        assertTrue(queue.around(down) { seenTouching = queue.touching(); true })
        assertTrue("Down before the views see it", seenTouching)
        queue.request()
        pass(1000)
        assertEquals(0, renders)
        assertFalse(queue.around(up) { seenTouching = queue.touching(); false })
        assertTrue("Still down while the views handle the lift", seenTouching)
        assertFalse(queue.touching())
        pass(RenderQueue.AFTER_TOUCH_MS)
        assertEquals(1, renders)
        down.recycle()
        up.recycle()
    }
}
