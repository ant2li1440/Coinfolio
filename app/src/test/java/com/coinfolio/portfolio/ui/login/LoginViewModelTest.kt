package com.coinfolio.portfolio.ui.login

import android.app.Activity
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.FakeGoogleAccounts
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.GoogleAnswer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Google's answer turns into a Firebase sign-in or one message, kept by the model, said in the app's language:
 * Russian, its own, unless a test says otherwise (a test application starts in the language of Robolectric's en-US).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class FakeGateway : AuthGateway {
        val tokens = mutableListOf<String>()
        var answer = CompletableDeferred<Unit>()
        override suspend fun signInWithGoogle(idToken: String) {
            tokens += idToken
            answer.await()
        }
    }

    private val gateway = FakeGateway()
    private val accounts = FakeGoogleAccounts()
    private val model = LoginViewModel(gateway, accounts)

    /** The screen Google's choice is shown over. */
    private val activity = Robolectric.buildActivity(Activity::class.java).get()

    @Before fun main() {
        Dispatchers.setMain(dispatcher)
        AppLanguage.use(false)
    }

    @After fun reset() {
        Dispatchers.resetMain()
        AppLanguage.use(false)
    }

    /** The message shown now, as the sign-in page says it. */
    private fun message() = model.state.value.message?.said(RuntimeEnvironment.getApplication())

    @Test fun tokenSignsInOnceAndIsBusyUntilFirebaseAnswers() = runTest(dispatcher) {
        model.onGoogleAccount("token-1")
        model.onGoogleAccount("token-2") // a second tap while busy is ignored
        advanceUntilIdle()
        assertTrue(model.state.value.busy)
        assertEquals(listOf("token-1"), gateway.tokens)
        gateway.answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(LoginUiState(), model.state.value)
    }

    @Test fun firebaseFailureBecomesOneMessage() = runTest(dispatcher) {
        model.onGoogleAccount("token")
        gateway.answer.completeExceptionally(IllegalStateException("сеть недоступна"))
        advanceUntilIdle()
        assertFalse(model.state.value.busy)
        assertEquals("Ошибка входа: сеть недоступна", message())
        model.messageShown()
        assertNull(model.state.value.message)
    }

    @Test fun theChoiceOfAccountKeepsTheButtonBusyAndTheAccountChosenSignsIn() = runTest(dispatcher) {
        val choice = CompletableDeferred<GoogleAnswer>()
        accounts.later = choice
        model.signIn(activity)
        model.signIn(activity) // a second tap while the choice is open is ignored
        advanceUntilIdle()
        assertTrue(model.state.value.busy)
        assertEquals(listOf(activity), accounts.shownOver)
        choice.complete(GoogleAnswer.Account("token-1"))
        advanceUntilIdle()
        assertTrue("Busy until Firebase answers", model.state.value.busy)
        assertEquals(listOf("token-1"), gateway.tokens)
        gateway.answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(LoginUiState(), model.state.value)
    }

    @Test fun aClosedChoiceSaysNothing() = runTest(dispatcher) {
        accounts.answer = GoogleAnswer.Closed
        model.signIn(activity)
        advanceUntilIdle()
        assertEquals(LoginUiState(), model.state.value)
        assertTrue(gateway.tokens.isEmpty())
    }

    @Test fun whatGoogleSaysWhenItGivesNoAccountIsSaid() = runTest(dispatcher) {
        accounts.answer = GoogleAnswer.Failed("[16] Account reauth failed.")
        model.signIn(activity)
        advanceUntilIdle()
        assertFalse(model.state.value.busy)
        assertEquals("Не удалось войти через Google: [16] Account reauth failed.", message())
        assertTrue(gateway.tokens.isEmpty())
    }

    @Test fun anErrorNoAnswerCoversIsSaidAndTheButtonFreed() = runTest(dispatcher) {
        accounts.thrown = SecurityException("no permission")
        model.signIn(activity)
        advanceUntilIdle()
        assertFalse(model.state.value.busy)
        assertEquals("Не удалось войти через Google: no permission", message())
    }

    @Test fun signingOutForgetsTheAccountChosen() = runTest(dispatcher) {
        model.signedOut()
        advanceUntilIdle()
        assertEquals(1, accounts.forgotten)
    }

    @Test fun inEnglishTheMessagesAreInEnglish() = runTest(dispatcher) {
        AppLanguage.use(true)
        accounts.answer = GoogleAnswer.Failed("[16] Account reauth failed.")
        model.signIn(activity)
        advanceUntilIdle()
        assertEquals("Could not sign in with Google: [16] Account reauth failed.", message())
        model.onGoogleAccount("token")
        gateway.answer.completeExceptionally(IllegalStateException("network unreachable"))
        advanceUntilIdle()
        assertEquals("Sign-in error: network unreachable", message())
    }
}
