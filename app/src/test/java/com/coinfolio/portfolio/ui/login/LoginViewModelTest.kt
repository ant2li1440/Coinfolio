package com.coinfolio.portfolio.ui.login

import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.data.AuthGateway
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Google's answer turns into a Firebase sign-in or one message, without the activity, said in the app's language:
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
    private val model = LoginViewModel(gateway)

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

    @Test fun missingTokenAndGoogleErrorsExplainThemselves() {
        model.onGoogleAccount(null)
        assertEquals("Google не вернул токен входа.", message())
        assertTrue(gateway.tokens.isEmpty())
        model.onGoogleFailure(10)
        assertEquals("Настройка Google-входа не завершена: проверьте SHA-1 в Firebase и обновите " +
            "google-services.json.", message())
        model.onGoogleFailure(12501)
        assertEquals("Не удалось войти через Google (код 12501).", message())
    }

    @Test fun inEnglishTheMessagesAreInEnglish() = runTest(dispatcher) {
        AppLanguage.use(true)
        model.onGoogleAccount(null)
        assertEquals("Google returned no sign-in token.", message())
        model.onGoogleFailure(12501)
        assertEquals("Could not sign in with Google (code 12501).", message())
        model.onGoogleAccount("token")
        gateway.answer.completeExceptionally(IllegalStateException("network unreachable"))
        advanceUntilIdle()
        assertEquals("Sign-in error: network unreachable", message())
    }
}
