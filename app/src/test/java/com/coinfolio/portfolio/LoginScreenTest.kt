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
import com.coinfolio.portfolio.ui.login.LoginViewModel
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    /**
     * Play Services reads its version from the manifest once per JVM, through the first app context
     * it was given. An earlier test's app, already torn down, can leave 0 there, and then
     * `getSignInIntent` fails with a missing manifest value. Both caches are forgotten, so this
     * test's app is read. The names are those of play-services-basement 18.x; after an upgrade this
     * fails loudly rather than silently.
     */
    private fun forgetPlayServicesManifestCache() {
        val reader = Class.forName("com.google.android.gms.common.internal.zzah")
        reader.getDeclaredField("zzb").apply { isAccessible = true }.setBoolean(null, false)
        val wrappers = Class.forName("com.google.android.gms.common.wrappers.Wrappers")
        val shared = wrappers.getDeclaredField("zza").apply { isAccessible = true }.get(null)
        wrappers.getDeclaredField("zzb").apply { isAccessible = true }.set(shared, null)
    }

    @Before fun start() {
        forgetPlayServicesManifestCache()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        AppContainer.of(app).replaceAuth(gateway)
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
        val started = shadowOf(controller.get()).nextStartedActivityForResult
        assertNotNull("Google sign-in intent", started)
        // The screen Google's sign-in client gives, started for its answer (the code is Android's to give, not ours).
        val google = controller.get().signIn.googleClient().signInIntent
        assertTrue("Google sign-in intent", google.filterEquals(started.intent))
    }

    @Test fun messagesAreToastedOnce() {
        model().onGoogleFailure(7)
        idle()
        assertEquals("Не удалось войти через Google (код 7).", ShadowToast.getTextOfLatestToast())
        assertEquals(null, model().state.value.message)
    }

    @Test fun buttonIsDisabledWhileSigningIn() {
        model().onGoogleAccount("token")
        idle()
        assertEquals(listOf("token"), gateway.tokens)
        compose.onNodeWithTag("login.google").assertIsNotEnabled()
    }
}
