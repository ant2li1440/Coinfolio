package com.coinfolio.portfolio.data

import android.content.Context
import android.content.SharedPreferences

/**
 * What of the app others may see, as its owner chose on «Безопасность»: pictures of its screens ([noPictures]), and the
 * amounts in its widget and notifications ([hidesOutside]). Kept in [choices], the device's settings; [locked] tells
 * whether the app is opened only by its owner ([AppLock.on]).
 */
class ScreenPrivacy(private val choices: SharedPreferences, private val locked: () -> Boolean) {
    /** Android takes no picture and no video of the app's screens, and does not show them among the recent apps. */
    var noPictures: Boolean
        get() = choices.getBoolean(KEY_NO_PICTURES, false)
        set(value) = choices.edit().putBoolean(KEY_NO_PICTURES, value).apply()

    /**
     * No amounts outside the app. Until its owner has chosen, as the lock is: an app opened by a fingerprint alone does
     * not tell on the phone's home screen what it keeps.
     */
    var hidesOutside: Boolean
        get() = choices.getBoolean(KEY_HIDES_OUTSIDE, locked())
        set(value) = choices.edit().putBoolean(KEY_HIDES_OUTSIDE, value).apply()

    companion object {
        const val KEY_NO_PICTURES = "noScreenPictures"
        const val KEY_HIDES_OUTSIDE = "amountsHiddenOutside"

        /** The choices made on this phone. */
        fun of(context: Context): ScreenPrivacy = ScreenPrivacy(
            context.getSharedPreferences(SettingsRepository.DEVICE_PREFS, Context.MODE_PRIVATE),
        ) { AppLock.isOn(context) }
    }
}
