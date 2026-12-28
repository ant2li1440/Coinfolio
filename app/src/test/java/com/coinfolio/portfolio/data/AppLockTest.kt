package com.coinfolio.portfolio.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** When the app is locked: at each start of the process, and after it was left for longer than its owner chose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppLockTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("lock-test", Context.MODE_PRIVATE)
    private var now = 1_000_000L
    private var secured = true

    /** The lock as a new process of the app makes it. */
    private fun process() = AppLock(prefs, { secured }, { now })

    /** An open app on the screen, its lock on. */
    private fun opened(delay: LockDelay = LockDelay.MINUTE) = process().apply {
        this.delay = delay
        shown()
        choose(true)
    }

    private fun AppLock.away(ms: Long) {
        gone(false)
        now += ms
        shown()
    }

    @Test fun nothingIsLockedUntilTheOwnerChoosesIt() {
        val lock = process()
        lock.shown()
        assertFalse(lock.on)
        assertFalse(lock.locked())
        lock.away(DAY)
        assertFalse(lock.locked())
        assertEquals(LockDelay.MINUTE, lock.delay)
    }

    @Test fun turningItOnKeepsTheAppOpen() {
        val lock = opened()
        assertTrue(lock.on)
        assertFalse(lock.locked())
    }

    @Test fun aNewProcessStartsLocked() {
        opened()
        val lock = process()
        lock.shown()
        assertTrue(lock.locked())
        lock.opened()
        assertFalse(lock.locked())
    }

    @Test fun itLocksOnlyAfterTheChosenTimeAway() {
        val lock = opened(LockDelay.FIVE)
        lock.away(5 * MINUTE - 1)
        assertFalse(lock.locked())
        // The time away is counted anew each time: two short leaves are not one long.
        lock.away(5 * MINUTE - 1)
        assertFalse(lock.locked())
        lock.away(5 * MINUTE)
        assertTrue(lock.locked())
    }

    @Test fun itLocksAtOnceWhenSoChosen() {
        val lock = opened(LockDelay.AT_ONCE)
        assertFalse(lock.locked())
        lock.away(0)
        assertTrue(lock.locked())
    }

    @Test fun aLockedAppStaysLockedHoweverOftenItIsShown() {
        val lock = opened()
        lock.away(MINUTE)
        assertTrue(lock.locked())
        lock.away(0)
        assertTrue(lock.locked())
        lock.away(1)
        assertTrue(lock.locked())
        lock.opened()
        assertFalse(lock.locked())
        lock.away(MINUTE - 1)
        assertFalse(lock.locked())
    }

    /** Another screen of the app over the first: the first goes out of sight only once the other is there. */
    @Test fun goingFromOneScreenOfTheAppToAnotherIsNoLeaving() {
        val lock = opened(LockDelay.AT_ONCE)
        lock.shown()
        lock.gone(false)
        now += DAY
        assertFalse(lock.locked())
        lock.gone(false)
        lock.shown()
        assertTrue(lock.locked())
    }

    @Test fun turningThePhoneIsNoLeaving() {
        val lock = opened(LockDelay.AT_ONCE)
        lock.gone(true)
        now += MINUTE
        lock.shown()
        assertFalse(lock.locked())
    }

    /** Without the phone's own lock nobody could be recognised: the app would be lost to its owner. */
    @Test fun aPhoneWithoutAScreenLockIsNotLockedOut() {
        opened()
        secured = false
        val lock = process()
        lock.shown()
        assertFalse(lock.possible)
        assertFalse(lock.on)
        assertFalse(lock.locked())
        secured = true
        assertTrue("The choice was kept", process().locked())
    }

    @Test fun theChoiceIsKeptAndCanBeTakenBack() {
        opened(LockDelay.QUARTER)
        assertEquals(LockDelay.QUARTER, process().delay)
        process().choose(false)
        assertFalse(process().on)
        assertFalse(process().locked())
    }

    @Test fun aDelayTheAppDoesNotKnowIsAMinute() {
        prefs.edit().putInt(AppLock.KEY_MINUTES, 7).apply()
        assertEquals(LockDelay.MINUTE, process().delay)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val DAY = 86_400_000L
    }
}
