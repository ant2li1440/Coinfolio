package com.coinfolio.portfolio

import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.GoogleAnswer
import com.coinfolio.portfolio.ui.login.LoginViewModel
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** The signed-out page of the real MainActivity: the Compose card and its Google button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class LoginScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>

    /** Records tokens and never answers: the unit tests never reach Firebase. */
    private val gateway = object : AuthGateway {
        val tokens = mutableListOf<String>()
        override suspend fun signInWithGoogle(idToken: String) {
            tokens += idToken
            kotlinx.coroutines.awaitCancellation()
        }
    }

    /** Google's choice of account, answered by the test: the unit tests never reach Google. */
    private val accounts = FakeGoogleAccounts()

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        AppContainer.of(app).replaceAuth(gateway)
        AppContainer.of(app).replaceGoogleAccounts(accounts)
        OfflineQuotes.install(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun model() = ViewModelProvider(controller.get()).get(LoginViewModel::class.java)

    @Test fun signedOutShowsTheCardAndTheButtonStartsGoogle() {
        compose.onNodeWithText("Все ваши активы в одном месте").assertExists()
        compose.onNodeWithText("Войти через Google").assertExists()
        compose.onNodeWithTag("login.google").assertIsEnabled().performClick()
        idle()
        assertEquals("Google's choice is shown over the screen", listOf(controller.get()), accounts.shownOver)
        assertEquals("The account chosen signs in to Firebase", listOf("token"), gateway.tokens)
        compose.onNodeWithTag("login.google").assertIsNotEnabled()
    }

    @Test fun messagesAreToastedOnce() {
        accounts.answer = GoogleAnswer.Failed("[28444] Developer console is not set up correctly.")
        compose.onNodeWithTag("login.google").performClick()
        idle()
        assertEquals(
            "Не удалось войти через Google: [28444] Developer console is not set up correctly.",
            ShadowToast.getTextOfLatestToast(),
        )
        assertEquals(null, model().state.value.message)
        assertTrue(gateway.tokens.isEmpty())
        compose.onNodeWithTag("login.google").assertIsEnabled()
    }

    @Test fun aClosedChoiceSaysNothing() {
        accounts.answer = GoogleAnswer.Closed
        compose.onNodeWithTag("login.google").performClick()
        idle()
        assertEquals(1, accounts.shownOver.size)
        assertEquals(0, ShadowToast.shownToastCount())
        assertTrue(gateway.tokens.isEmpty())
        compose.onNodeWithTag("login.google").assertIsEnabled()
    }

    @Test fun buttonIsDisabledWhileSigningIn() {
        model().onGoogleAccount("token")
        idle()
        assertEquals(listOf("token"), gateway.tokens)
        compose.onNodeWithTag("login.google").assertIsNotEnabled()
    }
}
