package com.coinfolio.portfolio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.coinfolio.portfolio.data.AppLock
import com.coinfolio.portfolio.ui.security.LockScreen

/**
 * The screen over the locked app: it covers all of it, its dialogs too, until the phone has recognised its owner
 * (OwnerCheck), and asks for them at once each time it comes into sight. Back leaves the app; it does not open it.
 *
 * It also asks for the owner before the lock is turned on or off (Purpose): then Back, or a refusal, changes nothing.
 * No other app can start it (the manifest does not export it).
 */
class LockActivity : ComponentActivity() {
    /** What is done once the owner is recognised. */
    enum class Purpose { OPEN, TURN_ON, TURN_OFF }

    private val lock: AppLock get() = AppContainer.of(this).appLock
    private val purpose: Purpose by lazy {
        val name = intent.getStringExtra(PURPOSE)
        Purpose.entries.firstOrNull { it.name == name } ?: Purpose.OPEN
    }
    private lateinit var owner: OwnerCheck
    private var asking = false
    private var answeredAt = -AGAIN_MS

    /** Why the phone could not tell its owner, in its own words. */
    private var why by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        AuroraTheme.applyThemeResource(this)
        super.onCreate(savedInstanceState)
        AuroraTheme.applyWindow(this)
        AppLanguage.direct(window)
        owner = AppContainer.of(this).ownerCheck(this)
        lifecycle.addObserver(ScreenWatch(this, lock))
        onBackPressedDispatcher.addCallback(this) {
            if (purpose == Purpose.OPEN) moveTaskToBack(true) else finish()
        }
        setContent { LockScreen(AuroraTheme.palette(this), why, ::ask) }
    }

    override fun onResume() {
        super.onResume()
        // Opened already: the lock was turned off, or the system brought back a screen that is no longer needed.
        if (purpose == Purpose.OPEN && !lock.locked()) finish()
        // Asked each time it comes into sight, but not again right after the answer: on some phones Android's own
        // question is a screen over this one, which comes back into sight as it closes.
        else if (!asking && SystemClock.elapsedRealtime() - answeredAt >= AGAIN_MS) ask()
    }

    override fun onDestroy() {
        owner.cancel()
        super.onDestroy()
    }

    private fun ask() {
        asking = true
        why = null
        val reason = when (purpose) {
            Purpose.OPEN -> R.string.lock_reason_open
            Purpose.TURN_ON -> R.string.lock_reason_on
            Purpose.TURN_OFF -> R.string.lock_reason_off
        }
        owner.ask(Texts.get(this, R.string.app_name), Texts.get(this, reason), ::answered)
    }

    private fun answered(answer: OwnerAnswer) {
        asking = false
        answeredAt = SystemClock.elapsedRealtime()
        when (answer) {
            OwnerAnswer.Passed -> {
                if (purpose == Purpose.OPEN) lock.opened() else turn(purpose == Purpose.TURN_ON)
                finish()
            }
            is OwnerAnswer.Refused -> {
                why = answer.why
                if (purpose != Purpose.OPEN) {
                    answer.why?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
                    finish()
                }
            }
        }
    }

    private fun turn(on: Boolean) {
        lock.choose(on)
        // Until chosen otherwise, the widget hides its amounts with the lock (ScreenPrivacy.hidesOutside).
        PortfolioWidget.updateAll(this)
    }

    companion object {
        private const val PURPOSE = "purpose"

        /** The least time between an answer and the next question asked without a tap. */
        private const val AGAIN_MS = 1_000L

        /** The screen over [context]'s, without an animation, so what is under it is not seen as it comes. */
        fun intent(context: Context, purpose: Purpose): Intent = Intent(context, LockActivity::class.java)
            .putExtra(PURPOSE, purpose.name).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}

/** Tells the [lock] when a screen of the app comes into sight and goes out of it. */
internal open class ScreenWatch(private val activity: ComponentActivity, private val lock: AppLock) :
    DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) = lock.shown()

    override fun onStop(owner: LifecycleOwner) = lock.gone(activity.isChangingConfigurations)
}
