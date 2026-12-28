package com.coinfolio.portfolio

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.coinfolio.portfolio.data.AppLock
import com.coinfolio.portfolio.data.BuildOrigin
import com.coinfolio.portfolio.data.ExchangeKeys
import com.coinfolio.portfolio.data.LockDelay
import com.coinfolio.portfolio.data.ScreenPrivacy
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.security.DataSection
import com.coinfolio.portfolio.ui.security.LockSection
import com.coinfolio.portfolio.ui.security.LockState
import com.coinfolio.portfolio.ui.security.PrivacySection
import com.coinfolio.portfolio.ui.security.PrivacyState
import com.coinfolio.portfolio.ui.security.ProtectionSection
import com.coinfolio.portfolio.ui.security.ProtectionState
import com.coinfolio.portfolio.ui.security.SecurityActions
import com.coinfolio.portfolio.ui.security.SecurityLook

/**
 * «Безопасность» (in the settings) under its heading: the lock of the app, what of it others may see, how it keeps
 * its secrets and who gets what from it ([openPolicy] opens the privacy policy, which names all of them). What it
 * shows is read again each time the screen comes back into sight ([refresh]): the lock is turned over LockActivity, and
 * the phone's own screen lock in the phone's settings.
 */
internal class SecurityScreen(
    private val activity: Activity,
    private val kit: ViewKit,
    private val openPolicy: Runnable,
) : SecurityActions {
    private val lock: AppLock get() = AppContainer.of(activity).appLock
    private var turned = 0
    private val privacy get() = ScreenPrivacy.of(activity)
    private var state by mutableStateOf(read())
    private var seen by mutableStateOf(readPrivacy())
    private var kept by mutableStateOf(readProtection())

    fun part(): PagePart {
        refresh()
        val look = SecurityLook(KitColors.from(kit.palette), kit.optionColors(), kit.palette.negative, kit.motion())
        return object : PagePart {
            @Composable
            override fun Content() = Column {
                LockSection(state, look, this@SecurityScreen)
                PrivacySection(seen, look, this@SecurityScreen)
                ProtectionSection(kept, look)
                DataSection(look, openPolicy::run)
            }
        }
    }

    fun refresh() {
        state = read()
        seen = readPrivacy()
        kept = readProtection()
    }

    private fun read() = LockState(lock.on, lock.delay, lock.possible, turned)

    private fun readPrivacy() = PrivacyState(privacy.noPictures, privacy.hidesOutside)

    private fun readProtection() = ProtectionState(ExchangeKeys.place(), BuildOrigin.of(activity))

    override fun turnLock(on: Boolean) {
        turned++
        refresh()
        val purpose = if (on) LockActivity.Purpose.TURN_ON else LockActivity.Purpose.TURN_OFF
        activity.startActivity(LockActivity.intent(activity, purpose))
    }

    override fun setDelay(delay: LockDelay) {
        lock.delay = delay
        refresh()
    }

    override fun openPhoneLock() {
        try {
            activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (ignored: ActivityNotFoundException) {
            // A phone without that page of its settings: the settings themselves, which every phone has.
            activity.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    override fun forbidPictures(on: Boolean) {
        privacy.noPictures = on
        ScreenGuard.protect(activity)
        refresh()
    }

    override fun hideOutside(on: Boolean) {
        privacy.hidesOutside = on
        PortfolioWidget.updateAll(activity)
        refresh()
    }
}
