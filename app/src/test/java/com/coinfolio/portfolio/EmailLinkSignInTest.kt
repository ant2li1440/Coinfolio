package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.signInLinkSettings
import com.coinfolio.portfolio.ui.login.LoginViewModel
import com.google.firebase.FirebaseApp
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * Sign-in by a link sent by email, in the real MainActivity: «Войти по ссылке на почту» on the sign-in card asks for
 * the address and sends the link there; the link, opened in the app, signs in with the address it went to, asked for
 * when the phone does not know it. The manifest opens the links of the Firebase project's own domain, the one they are
 * sent from. Firebase is a fake ([FakeAuthGateway]): the unit tests never reach it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class EmailLinkSignInTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val gateway = FakeAuthGateway()
    private val app get() = RuntimeEnvironment.getApplication()

    /** A sign-in link as Firebase sends it. */
    private val link = FakeAuthGateway.LINK + "abc"

    @Before fun prepare() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        AppContainer.of(app).replaceAuth(gateway)
        AppContainer.of(app).replaceGoogleAccounts(FakeGoogleAccounts())
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
    }

    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        AppLanguage.use(false)
    }

    /** The app started signed out, by the launcher or by opening [intent]. */
    private fun start(intent: Intent? = null) {
        controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        settle()
    }

    private fun activity() = controller!!.get()

    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun model() = ViewModelProvider(activity()).get(LoginViewModel::class.java)

    /** The address kept for the link, as the phone keeps it. */
    private var kept: String?
        get() = AppContainer.of(app).signInLinkEmail.email
        set(value) { AppContainer.of(app).signInLinkEmail.email = value }

    private fun opened(link: String) = Intent(Intent.ACTION_VIEW, Uri.parse(link))

    /** The dialog shown last, drawn after each layout as on a device. */
    private fun latest(): Dialog {
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        return dialog
    }

    /** «Войти по ссылке на почту» tapped: the form it opens. */
    private fun emailForm(): Dialog {
        compose.onNodeWithTag("login.email").assertIsEnabled().performClick()
        settle()
        return latest()
    }

    private fun texts(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    private fun field(dialog: Dialog): UiFields.Field =
        UiFields.all(dialog.window!!.decorView).also { assertEquals("Text fields", 1, it.size) }.single()

    private fun type(dialog: Dialog, value: String) {
        field(dialog).type(value)
        settle()
    }

    private fun press(dialog: Dialog) {
        assertTrue("The button handled the tap", UiDialogs.positive(dialog).press())
        settle()
    }

    /** A finger's tap on the form's field, just inside its text's start. */
    private fun tapField(dialog: Dialog) {
        val root = dialog.window!!.decorView
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val bounds = field(dialog).bounds
        val x = bounds.left + activity().resources.displayMetrics.density * TEXT_START_DP + 2 - origin[0]
        val y = bounds.exactCenterY() - origin[1]
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
    }

    @Test fun theCardOffersALinkByEmailUnusableWhileSigningIn() {
        start()
        compose.onNodeWithText("Войти по ссылке на почту").assertExists()
        compose.onNodeWithTag("login.email").assertIsEnabled()
        model().onGoogleAccount("token")
        settle()
        compose.onNodeWithTag("login.email").assertIsNotEnabled()
    }

    @Test fun theFormAsksForTheAddressAndSendsTheLinkThere() {
        start()
        val form = emailForm()
        assertEquals("Вход по ссылке", UiDialogs.title(form))
        val about = "Пришлём письмо со ссылкой. Откройте её на этом телефоне — и вы войдёте без пароля."
        assertTrue(texts(form).toString(), texts(form).containsAll(listOf(about, "Почта")))
        assertEquals("Отправить ссылку", UiDialogs.positive(form).text)
        assertEquals("Отмена", UiDialogs.negative(form).text)
        assertEquals("Empty: no link was sent before", "", field(form).text)
        tapField(form)
        val keyboard = UiFields.keyboard(form.window!!.decorView)
        assertEquals("The keyboard for an address", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            keyboard!! and InputType.TYPE_MASK_VARIATION)

        type(form, " anna@example.com ")
        press(form)

        assertEquals(listOf("anna@example.com"), gateway.sent)
        assertEquals("anna@example.com", kept)
        assertFalse("The form gave way", form.isShowing)
        val sent = latest()
        assertEquals("Проверьте почту", UiDialogs.title(sent))
        val where = "Ссылка для входа отправлена на anna@example.com. " +
            "Откройте письмо на этом телефоне и нажмите на ссылку."
        assertEquals(where, UiDialogs.message(sent))
        assertEquals("Понятно", UiDialogs.positive(sent).text)
        assertTrue("Nothing signed in yet", gateway.linkSignIns.isEmpty())
    }

    /**
     * The form open when the screen is made again (the phone turned, the system's language changed, or the app's
     * process ended in the background) opens again, still signed out, with the address typed in it; closed, it does
     * not.
     */
    @Test fun theFormOpensAgainWithTheAddressTypedWhenTheScreenIsMadeAgain() {
        start()
        val form = emailForm()
        type(form, "anna@exa")

        controller!!.recreate()
        settle()

        val again = latest()
        assertTrue("The form opens again", again !== form && again.isShowing)
        assertEquals("Вход по ссылке", UiDialogs.title(again))
        assertEquals("anna@exa", field(again).text)
        assertTrue(UiDialogs.negative(again).press())
        settle()
        controller!!.recreate()
        settle()
        assertTrue("Closed, it does not", ShadowDialog.getLatestDialog() === again)
    }

    @Test fun aWrongAddressIsSaidInTheFormWhichStaysOpen() {
        start()
        val form = emailForm()
        type(form, "anna")
        press(form)
        assertTrue(form.isShowing)
        assertTrue(texts(form).toString(), texts(form).contains("Проверьте адрес почты"))
        assertTrue(UiDialogs.positive(form).enabled)
        assertTrue(gateway.sent.isEmpty())
        assertNull(kept)
    }

    @Test fun theButtonWaitsForFirebaseAndWhatItSaysIsShownInTheForm() {
        start()
        gateway.sending = CompletableDeferred()
        val form = emailForm()
        type(form, "anna@example.com")
        press(form)
        assertTrue(texts(form).toString(), texts(form).contains("Отправляем ссылку…"))
        assertFalse("One link at a time", UiDialogs.positive(form).enabled)

        gateway.sending.completeExceptionally(IllegalStateException("quota"))
        settle()
        assertTrue(form.isShowing)
        assertTrue(texts(form).toString(), texts(form).contains("Не удалось отправить ссылку: quota"))
        assertTrue(UiDialogs.positive(form).enabled)
    }

    @Test fun theFormStartsFromTheAddressTheLastLinkWentTo() {
        kept = "anna@example.com"
        start()
        assertEquals("anna@example.com", field(emailForm()).text)
    }

    @Test fun aLinkThatStartsTheAppSignsInWithTheKeptAddressOnce() {
        kept = "anna@example.com"
        start(opened(link))
        assertEquals(listOf("anna@example.com" to link), gateway.linkSignIns)
        compose.onNodeWithTag("login.google").assertIsNotEnabled()

        controller!!.recreate()
        settle()
        assertEquals("Not again when the screen is made again", 1, gateway.linkSignIns.size)
    }

    @Test fun aLinkOpenedWhileTheAppIsOpenSignsIn() {
        val info = app.packageManager.getActivityInfo(android.content.ComponentName(app, MainActivity::class.java), 0)
        assertEquals("The open screen gets the link", ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
        start()
        kept = "anna@example.com"
        controller!!.newIntent(opened(link))
        settle()
        assertEquals(listOf("anna@example.com" to link), gateway.linkSignIns)
    }

    @Test fun signedInTheLinkSignsInOnceAndTheAddressIsForgotten() {
        kept = "anna@example.com"
        start(opened(link))
        gateway.answer.complete(Unit)
        settle()
        assertNull(kept)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test fun aLinkAskedForOnAnotherPhoneAsksForTheAddress() {
        start()
        controller!!.newIntent(opened(link))
        settle()
        assertTrue(gateway.linkSignIns.isEmpty())
        val form = latest()
        assertEquals("Подтвердите почту", UiDialogs.title(form))
        val about = "Введите адрес, на который пришла ссылка: она была запрошена не на этом телефоне."
        assertTrue(texts(form).toString(), texts(form).contains(about))
        assertEquals("Войти", UiDialogs.positive(form).text)

        type(form, "anna")
        press(form)
        assertTrue(form.isShowing)
        assertTrue(texts(form).toString(), texts(form).contains("Проверьте адрес почты"))

        type(form, "anna@example.com")
        press(form)
        assertFalse(form.isShowing)
        assertEquals(listOf("anna@example.com" to link), gateway.linkSignIns)
    }

    @Test fun aLinkThatDoesNotSignInIsSaid() {
        kept = "anna@example.com"
        start(opened(link))
        gateway.answer.completeExceptionally(IllegalStateException("The action code is invalid."))
        settle()
        assertEquals("Ошибка входа: The action code is invalid.", ShadowToast.getTextOfLatestToast())
        compose.onNodeWithTag("login.email").assertIsEnabled()
    }

    @Test fun signedInALinkIsOnlySaidToNeedASignOut() {
        start()
        val fixture = ScreensVisualTest()
        fixture.activity = activity()
        fixture.seed()
        kept = "anna@example.com"
        controller!!.newIntent(opened(link))
        settle()
        assertTrue(gateway.linkSignIns.isEmpty())
        assertEquals("Вы уже вошли. Чтобы войти по ссылке другим аккаунтом, сначала выйдите.",
            ShadowToast.getTextOfLatestToast())
    }

    @Test fun otherLinksAreLeftAlone() {
        kept = "anna@example.com"
        start(opened("https://example.com/__/auth/links?link=abc"))
        controller!!.newIntent(Intent(Intent.ACTION_SEND).setData(Uri.parse(link)))
        settle()
        assertTrue(gateway.linkSignIns.isEmpty())
        assertNull("No form", ShadowDialog.getLatestDialog())
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test fun theAppOpensTheLinksOfTheFirebaseProjectsDomainAndSendsThemFromIt() {
        val address = AppContainer.of(app).signInLinkAddress
        assertTrue(address.host, address.host.endsWith(".firebaseapp.com"))
        assertEquals("com.coinfolio.portfolio", address.packageName)
        val opens = { url: String ->
            app.packageManager.queryIntentActivities(opened(url).addCategory(Intent.CATEGORY_BROWSABLE), 0)
                .any { it.activityInfo.name == MainActivity::class.java.name }
        }
        assertTrue("The link Firebase sends", opens("https://${address.host}/__/auth/links?link=abc"))
        assertFalse("Another site", opens("https://example.com/__/auth/links?link=abc"))
        assertFalse("Another page of the domain", opens("https://${address.host}/index.html"))

        val settings = signInLinkSettings(address)
        assertEquals("https://${address.host}", settings.url)
        assertTrue("Opened by the app", settings.canHandleCodeInApp())
        assertEquals(address.host, settings.linkDomain)
        assertEquals("com.coinfolio.portfolio", settings.androidPackageName)
        assertFalse("Meant for this phone: not installed elsewhere", settings.androidInstallApp)
    }

    private companion object {
        const val SETTLE_STEPS = 10
        const val STEP_MS = 100L
        const val TEXT_START_DP = 12
    }
}
