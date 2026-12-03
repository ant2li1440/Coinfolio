package com.coinfolio.portfolio

import android.os.Looper
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.data.BalanceHistoryStore
import com.coinfolio.portfolio.domain.BalanceHistory
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The history download and chart lanes: one task at a time, cancelling interrupts it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SerialWorkTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

    private fun idleUntil(deadlineMs: Long = 5000, done: () -> Boolean) {
        val end = System.currentTimeMillis() + deadlineMs
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun tasksRunOneAtATimeInOrder() {
        val lane = SerialWork(Dispatchers.IO)
        val running = java.util.concurrent.atomic.AtomicInteger()
        val overlap = java.util.concurrent.atomic.AtomicBoolean()
        val order = Collections.synchronizedList(mutableListOf<Int>())
        val answers = mutableListOf<Int>()
        for (i in 1..5) lane.submit(activity, {
            if (running.incrementAndGet() > 1) overlap.set(true)
            Thread.sleep(10)
            order += i
            running.decrementAndGet()
            i
        }) { answers += it }
        idleUntil { answers.size == 5 }
        assertEquals(listOf(1, 2, 3, 4, 5), order)
        assertEquals(listOf(1, 2, 3, 4, 5), answers)
        assertTrue("two tasks ran at once", !overlap.get())
    }

    @Test fun cancellingInterruptsTheTaskAndDropsItsAnswer() {
        val lane = SerialWork(Dispatchers.IO)
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val answers = mutableListOf<String>()
        val job = lane.submit(activity, {
            started.countDown()
            try {
                Thread.sleep(10_000)
                "finished"
            } catch (e: InterruptedException) {
                interrupted.countDown()
                "interrupted"
            }
        }) { answers += it }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        Background.cancel(job)
        assertTrue("the thread was not interrupted", interrupted.await(5, TimeUnit.SECONDS))
        // The next task waits for the cancelled one, then runs and answers.
        lane.submit(activity, { "next" }) { answers += it }
        idleUntil { answers.isNotEmpty() }
        assertEquals(listOf("next"), answers)
    }

    /** A history write started on a screen still lands on disk after the screen is gone. */
    @Test fun historyWritesOutliveTheActivity() {
        val app = AppContainer.of(activity)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val store = BalanceHistoryStore(activity, "serial-work-test")
        val release = CountDownLatch(1)
        val saved = mutableListOf<Boolean>()
        // The first task holds the queue until the activity has been destroyed.
        app.historyDisk.submit(app.scope, { release.await(5, TimeUnit.SECONDS) }) { }
        app.historyDisk.submit(app.scope, { store.append(BalanceHistory.Record(1_000L, 120.0, 100.0)) }) {
            saved += it.success
        }
        // For contrast: the same queue in the screen's own scope is dropped with the screen.
        val screenAnswers = mutableListOf<Int>()
        app.historyDisk.submit(controller.get(), { 1 }) { screenAnswers += it }
        controller.pause().stop().destroy()
        release.countDown()
        idleUntil { saved.isNotEmpty() }
        assertEquals(listOf(true), saved)
        assertEquals(emptyList<Int>(), screenAnswers)
        val back = BalanceHistoryStore(activity, "serial-work-test").load().records
        assertEquals(1, back.size)
        assertEquals(120.0, back[0].totalValue, 0.0)
        assertEquals(100.0, back[0].invested, 0.0)
    }
}
