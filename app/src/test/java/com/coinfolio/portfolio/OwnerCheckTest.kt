package com.coinfolio.portfolio

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Looper
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What the app understands of the phone's answers about its owner. On Android 8 and 9 the phone's own screen is asked;
 * from Android 10 its prompt, which Robolectric cannot show, so only what it tells is checked here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OwnerCheckTest {
    private val said = mutableListOf<OwnerAnswer>()

    private fun started(): Pair<ComponentActivity, PhoneOwnerCheck> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val check = PhoneOwnerCheck(controller.get(), onScreen = true)
        controller.setup()
        return controller.get() to check
    }

    private fun answered(activity: Activity, asked: Intent, result: Int) {
        shadowOf(activity).receiveResult(asked, result, null)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun theScreenOfAndroidNineTellsTheOwner() {
        val (activity, check) = started()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        check.ask("Coinfolio", "Вход", said::add)
        val asked = shadowOf(activity).nextStartedActivity
        assertNotNull(asked)
        assertEquals(emptyList<OwnerAnswer>(), said)
        answered(activity, asked, Activity.RESULT_OK)
        assertEquals(listOf<OwnerAnswer>(OwnerAnswer.Passed), said)
    }

    @Test
    fun aScreenLeftWithoutAnAnswerIsNoOwner() {
        val (activity, check) = started()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        check.ask("Coinfolio", "Вход", said::add)
        answered(activity, shadowOf(activity).nextStartedActivity, Activity.RESULT_CANCELED)
        assertEquals(listOf<OwnerAnswer>(OwnerAnswer.Refused(null)), said)
    }

    @Test
    fun aQuestionTakenBackIsNotAnswered() {
        val (activity, check) = started()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        check.ask("Coinfolio", "Вход", said::add)
        check.cancel()
        answered(activity, shadowOf(activity).nextStartedActivity, Activity.RESULT_OK)
        assertEquals(emptyList<OwnerAnswer>(), said)
    }

    @Test
    fun aPhoneWithoutAScreenLockHasNoOwnerToAsk() {
        val (activity, check) = started()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(false)
        check.ask("Coinfolio", "Вход", said::add)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertEquals(listOf<OwnerAnswer>(OwnerAnswer.Refused(null)), said)
    }

    @Test
    fun thePromptsAnswersAreUnderstood() {
        val heard = PhoneOwnerCheck.Heard(said::add)
        heard.onAuthenticationFailed()
        assertEquals("Android goes on asking", emptyList<OwnerAnswer>(), said)
        heard.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "cancelled")
        heard.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "cancelled")
        heard.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT, "Too many attempts")
        heard.onAuthenticationSucceeded(null)
        assertEquals(
            listOf(OwnerAnswer.Refused(null), OwnerAnswer.Refused(null), OwnerAnswer.Refused("Too many attempts"),
                OwnerAnswer.Passed),
            said,
        )
    }
}
