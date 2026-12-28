package com.coinfolio.portfolio

import android.view.View
import androidx.activity.ComponentActivity
import androidx.lifecycle.LifecycleOwner
import com.coinfolio.portfolio.data.AppLock

/**
 * The way into the app's screen [activity]: when it comes into sight while the app is locked, LockActivity is put over
 * it, and what it shows, its [dialogs] too, is not drawn until the lock is open, so nothing of it is seen on the way.
 */
internal class AppGate(
    private val activity: ComponentActivity,
    private val lock: AppLock,
    private val dialogs: () -> AccountDialogs,
) : ScreenWatch(activity, lock) {
    override fun onStart(owner: LifecycleOwner) {
        super.onStart(owner)
        ScreenGuard.protect(activity)
        val locked = lock.locked()
        activity.findViewById<View>(android.R.id.content).visibility = if (locked) View.INVISIBLE else View.VISIBLE
        dialogs().cover(locked)
        if (locked) activity.startActivity(LockActivity.intent(activity, LockActivity.Purpose.OPEN))
    }
}
