package com.coinfolio.portfolio

import android.app.Dialog
import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import android.view.View
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.coinfolio.portfolio.data.AppLock
import com.coinfolio.portfolio.data.LockDelay
import com.google.firebase.FirebaseApp
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/**
 * The lock of the app in the real MainActivity: turned on and off on «Безопасность» only once the phone has recognised
 * its owner, put over the app and its dialogs when it comes back after a while, and opened by the owner alone. The
 * phone's answers are the test's own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class AppLockScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var main: ActivityController<MainActivity>
    private var over: ActivityController<LockActivity>? = null
    private val fixture = ScreensVisualTest()
    private val asked = mutableListOf<String>()
    private var answer: ((OwnerAnswer) -> Unit)? = null
    private val app get() = RuntimeEnvironment.getApplication()
    private val lock: AppLock get() = AppContainer.of(app).appLock

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        secured(true)
        AppContainer.of(app).replaceOwnerCheck {
            object : OwnerCheck {
                override fun ask(title: String, reason: String, answer: (OwnerAnswer) -> Unit) {
                    asked += "$title: $reason"
                    this@AppLockScreensTest.answer = answer
                }

                override fun cancel() {
                    answer = null
                }
            }
        }
        main = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = main.get()
        fixture.seed()
    }

    @After fun stop() {
        AppLanguage.use(false)
        over?.close()
        main.close()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun secured(on: Boolean) =
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(on)

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun openSecurity() {
        fixture.set("selectedSection", "settings")
        fixture.invoke("render")
        idle()
        compose.onNodeWithTag("settings.security").performClick()
        idle()
    }

    /** Android puts the screen the app has asked for over the app's own, as it does on a phone. */
    private fun covered(): LockActivity {
        val intent = shadowOf(main.get()).nextStartedActivity
        assertEquals(LockActivity::class.java.name, intent.component?.className)
        main.pause()
        val controller = Robolectric.buildActivity(LockActivity::class.java, intent).setup()
        over = controller
        main.stop()
        idle()
        return controller.get()
    }

    /** The phone says [said] of its owner; the screen over the app goes if it is done, and the app's is back. */
    private fun answered(said: OwnerAnswer) {
        requireNotNull(answer).invoke(said)
        idle()
        val controller = requireNotNull(over)
        if (!controller.get().isFinishing) return
        controller.pause()
        main.restart().start().resume()
        controller.stop().destroy()
        over = null
        idle()
    }

    /** The app is left and seen again after [away]. */
    private fun leave(away: Duration) {
        main.pause().stop()
        shadowOf(Looper.getMainLooper()).idleFor(away)
        main.restart().start().resume()
        idle()
    }

    private fun content(): View = main.get().findViewById(android.R.id.content)

    private fun turnedOn(delay: LockDelay = LockDelay.MINUTE) {
        lock.delay = delay
        lock.choose(true)
    }

    /** Under its switches the page says how the app keeps its secrets, whose build it is and who gets what. */
    @Test fun thePageSaysWhereTheDataGoes() {
        openSecurity()
        for (said in listOf(
            "Ключи бирж и список кошельков хранятся на телефоне зашифрованными (AES-256).",
            "Это сборка для проверки, не для обычной установки.",
            "Только список монет и валют, без количества и сумм.",
        )) {
            compose.onNodeWithText(said).assertExists()
        }
        compose.onNodeWithText("Конфиденциальность").performScrollTo().performClick()
        idle()
        val opened = shadowOf(main.get()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://ant2li1440.github.io/Coinfolio/privacy.html", opened.dataString)
    }

    @Test fun theLockIsTurnedOnOnlyByTheOwner() {
        openSecurity()
        assertEquals("security", fixture.get("selectedSection"))
        compose.onNodeWithText(SWITCH).assertIsOff().performClick()
        covered()
        assertEquals(listOf("Coinfolio: Включить защиту входа"), asked)
        assertFalse(lock.on)
        answered(OwnerAnswer.Refused(null))
        compose.onNodeWithText(SWITCH).assertIsOff()
        assertNull("The app itself is open", shadowOf(main.get()).nextStartedActivity)
        compose.onNodeWithText(SWITCH).performClick()
        covered()
        answered(OwnerAnswer.Passed)
        assertTrue(lock.on)
        compose.onNodeWithText(SWITCH).assertIsOn()
        assertNull(shadowOf(main.get()).nextStartedActivity)
        assertEquals(View.VISIBLE, content().visibility)
    }

    @Test fun theLockIsTurnedOffOnlyByTheOwner() {
        turnedOn()
        openSecurity()
        compose.onNodeWithText(SWITCH).assertIsOn().performClick()
        covered()
        assertEquals(listOf("Coinfolio: Выключить защиту входа"), asked)
        answered(OwnerAnswer.Refused("Слишком много попыток"))
        assertEquals("Слишком много попыток", ShadowToast.getTextOfLatestToast())
        assertTrue(lock.on)
        compose.onNodeWithText(SWITCH).assertIsOn().performClick()
        covered()
        answered(OwnerAnswer.Passed)
        assertFalse(lock.on)
        compose.onNodeWithText(SWITCH).assertIsOff()
    }

    @Test fun theDelayIsChosenOnThePage() {
        turnedOn()
        openSecurity()
        compose.onNodeWithContentDescription("Блокировать: 1 мин, выбрано").assertExists()
        compose.onNodeWithContentDescription("Блокировать: 5 мин").performClick()
        idle()
        assertEquals(LockDelay.FIVE, lock.delay)
        compose.onNodeWithContentDescription("Блокировать: 5 мин, выбрано").assertExists()
    }

    @Test fun backFromThePageGoesToTheSettings() {
        openSecurity()
        main.get().onBackPressedDispatcher.onBackPressed()
        idle()
        assertEquals("settings", fixture.get("selectedSection"))
        compose.onNodeWithText("Вход в приложение не защищён").assertExists()
    }

    @Test fun withoutAScreenLockThePageSaysWhatToDo() {
        secured(false)
        openSecurity()
        compose.onNodeWithText(SWITCH).assertDoesNotExist()
        compose.onNodeWithText("Открыть настройки телефона").performClick()
        assertEquals(Settings.ACTION_SECURITY_SETTINGS, shadowOf(main.get()).nextStartedActivity.action)
        // The phone's lock was set there: the page offers the switch as soon as the app is seen again.
        secured(true)
        leave(Duration.ofSeconds(20))
        compose.onNodeWithText(SWITCH).assertIsOff()
    }

    @Test fun theAppLeftForLongIsCoveredWithItsDialogs() {
        turnedOn()
        fixture.set("selectedSection", "settings")
        fixture.invoke("render")
        idle()
        compose.onNodeWithTag("settings.account").performClick()
        idle()
        val dialog = dialog()
        leave(Duration.ofSeconds(59))
        assertNull("Not away for long", shadowOf(main.get()).nextStartedActivity)
        assertEquals(View.VISIBLE, content().visibility)
        leave(Duration.ofSeconds(60))
        assertEquals(View.INVISIBLE, content().visibility)
        assertEquals(View.INVISIBLE, dialog.findViewById<View>(android.R.id.content).visibility)
        assertTrue("The dialog stays under the lock", dialog.isShowing)
        covered()
        assertEquals(listOf("Coinfolio: Вход в приложение"), asked)
        answered(OwnerAnswer.Passed)
        assertEquals(View.VISIBLE, content().visibility)
        assertTrue("The dialog is where it was", dialog.isShowing)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(android.R.id.content).visibility)
        assertNull(shadowOf(main.get()).nextStartedActivity)
    }

    @Test fun whoIsNotTheOwnerStaysOutside() {
        turnedOn(LockDelay.AT_ONCE)
        leave(Duration.ZERO)
        val screen = covered()
        answered(OwnerAnswer.Refused("Слишком много попыток"))
        assertFalse(screen.isFinishing)
        assertTrue(lock.locked())
        compose.onNodeWithText("Слишком много попыток").assertExists()
        screen.onBackPressedDispatcher.onBackPressed()
        assertFalse("Back leaves the app, it does not open it", screen.isFinishing)
        compose.onNodeWithTag("lock.open").performClick()
        assertEquals("Asked again", 2, asked.size)
        answered(OwnerAnswer.Passed)
        assertFalse(lock.locked())
        assertEquals(View.VISIBLE, content().visibility)
    }

    /** Android's question may be a screen of its own: when it closes, the lock's comes into sight, and does not ask. */
    @Test fun aRefusalIsNotFollowedByAnotherQuestionAtOnce() {
        turnedOn(LockDelay.AT_ONCE)
        leave(Duration.ZERO)
        covered()
        answered(OwnerAnswer.Refused(null))
        requireNotNull(over).pause().resume()
        assertEquals(1, asked.size)
        // Left and seen again later, it asks at once, without a tap.
        requireNotNull(over).pause().stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        requireNotNull(over).restart().start().resume()
        assertEquals(2, asked.size)
    }

    @Test fun aScreenOfTheLockNoLongerNeededCloses() {
        val controller = Robolectric.buildActivity(
            LockActivity::class.java,
            LockActivity.intent(app, LockActivity.Purpose.OPEN),
        ).setup()
        assertTrue(controller.get().isFinishing)
        assertEquals(emptyList<String>(), asked)
        controller.close()
    }

    /** Without the extra that says what for, it opens the lock and turns nothing off. */
    @Test fun aScreenStartedWithoutAPurposeOnlyOpens() {
        turnedOn()
        leave(Duration.ofMinutes(2))
        shadowOf(main.get()).nextStartedActivity
        val controller = Robolectric.buildActivity(LockActivity::class.java, Intent(app, LockActivity::class.java))
        over = controller.setup()
        requireNotNull(answer).invoke(OwnerAnswer.Passed)
        assertTrue(lock.on)
        assertFalse(lock.locked())
    }

    private fun dialog(): Dialog {
        @Suppress("UNCHECKED_CAST")
        val dialogs = fixture.get("accountDialogs") as List<Dialog>
        return dialogs.last { it.isShowing }
    }

    private companion object {
        const val SWITCH = "Вход по отпечатку или коду телефона"
        const val DRAIN_MS = 500L
    }
}
