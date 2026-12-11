package com.coinfolio.portfolio.ui.login

import android.app.Activity
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.FakeAuthGateway
import com.coinfolio.portfolio.FakeGoogleAccounts
import com.coinfolio.portfolio.KeptLinkEmail
import com.coinfolio.portfolio.data.GoogleAnswer
import com.coinfolio.portfolio.ui.UiText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
 * Google's answer, or a sign-in link sent by email and opened, turns into a Firebase sign-in or one message, kept by
 * the model, said in the app's language: Russian, its own, unless a test says otherwise (a test application starts in
 * the language of Robolectric's en-US).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private val gateway = FakeAuthGateway()
    private val accounts = FakeGoogleAccounts()
    private val kept = KeptLinkEmail()
    private val model = LoginViewModel(gateway, accounts, kept)

    /** A sign-in link as Firebase sends it. */
    private val link = FakeAuthGateway.LINK + "abc"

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

    private fun UiText?.said(): String? = this?.said(RuntimeEnvironment.getApplication())

    /** What the form is answered when a link is sent to [typed]: null once sent, else what is wrong. */
    private fun TestScope.sendLink(typed: String): List<String?> {
        val answers = mutableListOf<String?>()
        model.sendLink(typed) { answers += it.said() }
        advanceUntilIdle()
        return answers
    }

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

    @Test fun aLinkGoesToTheAddressTypedWhichIsKeptForIt() = runTest(dispatcher) {
        assertNull(model.emailWaiting)
        assertEquals(listOf(null), sendLink("  anna@example.com "))
        assertEquals("Sent to the address without the spaces around it", listOf("anna@example.com"), gateway.sent)
        assertEquals("anna@example.com", kept.email)
        assertEquals("anna@example.com", model.emailWaiting)
        assertEquals("Sending signs in nobody", LoginUiState(), model.state.value)
    }

    @Test fun anAddressThatCannotBeOneIsSaidWrongAndNothingIsSent() = runTest(dispatcher) {
        for (typed in listOf("", "anna", "anna@", "@example.com", "anna@example", "an na@example.com", "a@b@c.com")) {
            assertEquals(typed, listOf("Проверьте адрес почты"), sendLink(typed))
        }
        assertTrue(gateway.sent.isEmpty())
        assertNull(kept.email)
    }

    @Test fun whatFirebaseSaysWhenTheLinkIsNotSentIsSaid() = runTest(dispatcher) {
        gateway.sending = CompletableDeferred<Unit>().apply { completeExceptionally(IllegalStateException("quota")) }
        assertEquals(listOf("Не удалось отправить ссылку: quota"), sendLink("anna@example.com"))
        assertEquals("The address stays, for the form to start from", "anna@example.com", kept.email)
    }

    @Test fun theFormHearsNothingBeforeFirebaseAnswers() = runTest(dispatcher) {
        gateway.sending = CompletableDeferred()
        val answers = mutableListOf<String?>()
        model.sendLink("anna@example.com") { answers += it.said() }
        advanceUntilIdle()
        assertTrue(answers.isEmpty())
        gateway.sending.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(null), answers)
    }

    @Test fun anOpenedLinkSignsInWithTheKeptAddressWhichIsThenForgotten() = runTest(dispatcher) {
        kept.email = "anna@example.com"
        assertTrue(model.isSignInLink(link))
        assertFalse(model.isSignInLink("https://example.com/"))
        assertTrue(model.openLink(link))
        advanceUntilIdle()
        assertTrue("Busy until Firebase answers", model.state.value.busy)
        assertEquals(listOf("anna@example.com" to link), gateway.linkSignIns)
        gateway.answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(LoginUiState(), model.state.value)
        assertNull(kept.email)
    }

    @Test fun aLinkWithNoAddressKeptSignsInOnceTheAddressIsGiven() = runTest(dispatcher) {
        assertFalse("The address is asked for", model.openLink(link))
        advanceUntilIdle()
        assertTrue(gateway.linkSignIns.isEmpty())
        assertEquals("Проверьте адрес почты", model.signInWithLink("anna", link).said())
        assertTrue(gateway.linkSignIns.isEmpty())
        assertNull(model.signInWithLink(" anna@example.com ", link))
        advanceUntilIdle()
        assertEquals(listOf("anna@example.com" to link), gateway.linkSignIns)
        assertTrue(model.state.value.busy)
    }

    @Test fun aLinkThatDoesNotSignInIsSaidAndTheAddressKept() = runTest(dispatcher) {
        kept.email = "anna@example.com"
        model.openLink(link)
        gateway.answer.completeExceptionally(IllegalStateException("The action code is invalid."))
        advanceUntilIdle()
        assertFalse(model.state.value.busy)
        assertEquals("Ошибка входа: The action code is invalid.", message())
        assertEquals("anna@example.com", kept.email)
    }

    @Test fun inEnglishWhatTheLinkFormHearsIsInEnglish() = runTest(dispatcher) {
        AppLanguage.use(true)
        assertEquals(listOf("Check the email address"), sendLink("anna"))
        gateway.sending = CompletableDeferred<Unit>().apply { completeExceptionally(IllegalStateException("quota")) }
        assertEquals(listOf("Could not send the link: quota"), sendLink("anna@example.com"))
    }
}
