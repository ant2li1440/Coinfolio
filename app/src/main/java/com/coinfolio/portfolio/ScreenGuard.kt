package com.coinfolio.portfolio

import android.app.Activity
import android.app.Dialog
import android.os.Build
import android.view.WindowManager
import com.coinfolio.portfolio.data.AppLock
import com.coinfolio.portfolio.data.ScreenPrivacy

/** Keeps the app's windows out of screenshots, screen recordings and the list of recent apps, as was chosen. */
internal object ScreenGuard {
    private const val SECURE = WindowManager.LayoutParams.FLAG_SECURE

    /**
     * The app's screen [activity] takes the choice made on «Безопасность» ([ScreenPrivacy.noPictures]). With the lock
     * of the app on, the list of recent apps shows nothing of it either, whatever was chosen (from Android 13, the
     * first that can be asked for this alone).
     */
    fun protect(activity: Activity) {
        val secure = ScreenPrivacy.of(activity).noPictures
        activity.window.setFlags(if (secure) SECURE else 0, SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            activity.setRecentsScreenshotEnabled(!AppLock.isOn(activity))
    }

    /** The same for a window of the app's own over its screen, before it is shown. */
    @JvmStatic fun protect(dialog: Dialog) {
        if (ScreenPrivacy.of(dialog.context).noPictures) secret(dialog)
    }

    /** A window with a secret in it is in no picture, whatever was chosen. */
    @JvmStatic fun secret(dialog: Dialog) {
        dialog.window?.addFlags(SECURE)
    }
}
