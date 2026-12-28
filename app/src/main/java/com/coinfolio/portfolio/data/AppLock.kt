package com.coinfolio.portfolio.data

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock

/** How long the app may be left before it locks itself, in [minutes]. */
@Suppress("MagicNumber") // each number is what its name says
enum class LockDelay(val minutes: Int) {
    AT_ONCE(0), MINUTE(1), FIVE(5), QUARTER(15);

    companion object {
        /** The delay of [minutes]; one that is no choice of the app's is a minute. */
        fun of(minutes: Int): LockDelay = entries.firstOrNull { it.minutes == minutes } ?: MINUTE
    }
}

/**
 * The lock of the app: once its owner has chosen it, the app is seen only after the phone has made sure that its owner
 * is there (OwnerCheck), when the app starts and when it comes back after more than [delay] away. The choice is kept
 * in [choices], the device's settings; that the app is open is never kept, so a new process always starts locked.
 *
 * The lock leans on the phone's own: on a phone without a screen lock ([secured]) nobody could open the app, so there
 * it is off, whatever was chosen.
 *
 * The app's screens tell it when they come and go ([shown], [gone]), on the main thread; [clock] counts the
 * milliseconds since the phone started, so changing the phone's time opens nothing.
 */
class AppLock(
    private val choices: SharedPreferences,
    private val secured: () -> Boolean,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private var open = false

    /** When the last of the app's screens went out of sight; null while one is in sight. */
    private var leftAt: Long? = null
    private var screens = 0

    /** Whether the phone has a screen lock of its own, by which its owner can be known. */
    val possible: Boolean get() = secured()

    /** The owner chose the lock, and the phone can tell its owner. */
    val on: Boolean get() = choices.getBoolean(KEY_ON, false) && possible

    var delay: LockDelay
        get() = LockDelay.of(choices.getInt(KEY_MINUTES, LockDelay.MINUTE.minutes))
        set(value) = choices.edit().putInt(KEY_MINUTES, value.minutes).apply()

    /** The owner, just recognised by the phone, turns the lock on or off: the app stays open. */
    fun choose(on: Boolean) {
        choices.edit().putBoolean(KEY_ON, on).apply()
        opened()
    }

    /** The phone recognised its owner. */
    fun opened() {
        open = true
        leftAt = null
    }

    /** Whether the app must not be seen before its owner is recognised. */
    fun locked(): Boolean {
        if (!on) return false
        val left = leftAt
        if (left != null && clock() - left >= delay.minutes * MINUTE_MS) open = false
        return !open
    }

    /** A screen of the app comes into sight. */
    fun shown() {
        screens++
        if (!locked()) leftAt = null
    }

    /** A screen of the app went out of sight; [remade], it only comes again another way (the phone was turned). */
    fun gone(remade: Boolean) {
        screens = maxOf(0, screens - 1)
        if (screens == 0 && !remade && leftAt == null) leftAt = clock()
    }

    companion object {
        const val KEY_ON = "appLock"
        const val KEY_MINUTES = "appLockMinutes"
        private const val MINUTE_MS = 60_000L

        /** The lock of the app on this phone. */
        fun of(context: Context): AppLock = AppLock(
            context.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE),
            { secured(context) },
        )

        /** Whether the phone asks for a fingerprint, a face, a PIN, a pattern or a password. */
        private fun secured(context: Context): Boolean =
            context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

        /** Whether the lock was chosen on this phone and works ([on]). */
        fun isOn(context: Context): Boolean = of(context).on
    }
}
