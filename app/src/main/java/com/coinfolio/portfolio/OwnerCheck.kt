package com.coinfolio.portfolio

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi

/** What the phone answered when it was asked whether its owner is there. */
sealed interface OwnerAnswer {
    /** It is the owner. */
    data object Passed : OwnerAnswer

    /** It is not known to be: they changed their mind, or the phone could not tell and says [why]. */
    data class Refused(val why: String?) : OwnerAnswer
}

/** Asks the phone whether its owner is there. */
interface OwnerCheck {
    /** Asks under [title], with [reason] said below it; [answer] is told once, unless the question is taken back. */
    fun ask(title: String, reason: String, answer: (OwnerAnswer) -> Unit)

    /** Takes the question back: nothing is answered any more. */
    fun cancel()
}

/**
 * The phone's own question, over [activity]: a fingerprint or a face of the strong kind, or the PIN, pattern or
 * password the phone is unlocked with. Android asks and compares; the app learns only whether it was the owner. Made
 * before [activity] is started. Android 8 and 9 ask on a screen of their own ([onScreen]; a test, on any Android).
 */
class PhoneOwnerCheck(
    private val activity: ComponentActivity,
    private val onScreen: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q,
) : OwnerCheck {
    private var answer: ((OwnerAnswer) -> Unit)? = null
    private var asked: CancellationSignal? = null

    /** The screen of Android 8 and 9 that asks for the phone's PIN, pattern, password or fingerprint. */
    private val screen = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        tell(if (it.resultCode == Activity.RESULT_OK) OwnerAnswer.Passed else OwnerAnswer.Refused(null))
    }

    override fun ask(title: String, reason: String, answer: (OwnerAnswer) -> Unit) {
        cancel()
        this.answer = answer
        val prompted = !onScreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (prompted) prompt(title, reason) else askOnScreen(title, reason)
    }

    override fun cancel() {
        answer = null
        asked?.cancel()
        asked = null
    }

    private fun tell(said: OwnerAnswer) {
        val waiting = answer ?: return
        answer = null
        asked = null
        waiting(said)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun prompt(title: String, reason: String) {
        val signal = CancellationSignal()
        asked = signal
        val prompt = BiometricPrompt.Builder(activity).setTitle(title).setSubtitle(reason)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            prompt.setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION") // the way of Android 10; the one above came with Android 11
            prompt.setDeviceCredentialAllowed(true)
        }
        prompt.build().authenticate(signal, activity.mainExecutor, Heard(::tell))
    }

    @Suppress("DEPRECATION") // Android 8 and 9 have no other way to ask for the phone's PIN, pattern or password
    private fun askOnScreen(title: String, reason: String) {
        val keyguard = activity.getSystemService(KeyguardManager::class.java)
        val intent: Intent? = keyguard?.createConfirmDeviceCredentialIntent(title, reason)
        // Null on a phone without a screen lock: there is no owner to ask for (AppLock.possible).
        if (intent == null) tell(OwnerAnswer.Refused(null)) else screen.launch(intent)
    }

    /** What Android tells of its question. Of a finger it did not know it tells the owner itself, and asks on. */
    @RequiresApi(Build.VERSION_CODES.P)
    internal class Heard(private val tell: (OwnerAnswer) -> Unit) : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = tell(OwnerAnswer.Passed)

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
            val left = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
            tell(OwnerAnswer.Refused(if (left) null else errString?.toString()))
        }
    }
}
