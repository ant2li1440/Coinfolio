package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.ScrollView
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.ui.login.LoginViewModel
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The whole sign-in page in the real MainActivity, as it is drawn: the «Coinfolio» row with its theme switch, the
 * welcome picture and the card with the Google button; also while signing in (the button unusable). In the light and
 * dark themes, in English and in larger type, every pixel of the window; on a small screen in the largest type, where
 * the page is longer than the screen, at its top and at its end. Each is recorded in sign-in/. The pictures are
 * recorded while the page is a column of Views, so the page can be drawn another way (as one Compose view) and shown
 * to look the same.
 *
 * The picture is the theme's first (each launch picks one at random). Signing in never answers, so the button stays
 * unusable while it is drawn. A scrollbar is not drawn: it is not part of the page, and whether it shows depends on
 * how long ago the page moved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class SignInPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** Signing in that never answers: the unit tests never reach Firebase. */
    private val gateway = object : AuthGateway {
        override suspend fun signInWithGoogle(idToken: String) = awaitCancellation()
    }

    /** The app signed out, in [theme] and in English or Russian, with the theme's first picture. */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(english)
        AuroraTheme.setMode(app, theme)
        LivingArt.setMode(app, LivingArt.MODE_FIXED)
        LivingArt.setFixed(app, null)
        AppContainer.of(app).replaceAuth(gateway)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        settle()
        noScrollbar()
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
    }

    /** Runs what is due, with the clock moved on so the picture's fade and a page's motion end. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page's scrollbar is not drawn, whatever draws the page. */
    private fun noScrollbar() {
        (fixture.get("scroll") as View?)?.isVerticalScrollBarEnabled = false
        (fixture.get("column") as View?)?.isVerticalScrollBarEnabled = false
    }

    /** Signing in has started: the button is unusable until it answers. */
    private fun signingIn() {
        ViewModelProvider(fixture.activity).get(LoginViewModel::class.java).onGoogleAccount("token")
        settle()
    }

    /** Whether the page is longer than the screen shows it, whatever draws it: a scroll of Views or a Compose page. */
    private fun scrolls(): Boolean {
        val page = fixture.get("columnScroll") as ScrollState?
        if (fixture.get("column") != null) return page!!.maxValue > 0
        val scroll = fixture.get("scroll") as ScrollView
        return scroll.getChildAt(0).height > scroll.height - scroll.paddingTop - scroll.paddingBottom
    }

    /** Scrolls the page to its end, whatever draws it. */
    private fun scrollToEnd() {
        val page = fixture.get("columnScroll") as ScrollState?
        if (fixture.get("column") != null) {
            page!!.dispatchRawDelta(page.maxValue.toFloat())
        } else {
            // A ScrollView keeps a place past its end to its end (a place far past it would overflow its sum).
            val scroll = fixture.get("scroll") as ScrollView
            scroll.scrollTo(0, scroll.getChildAt(0).height)
        }
        settle()
    }

    /** The whole window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Draws the window and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, out: File?): String? {
        val drawn = drawn(fixture.activity.window.decorView)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) }
            ?: return "$name: not recorded"
        val differs = DrawnPictures.keepIfDifferent("SignInPageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    /** The page in each of [runs] ([look] names the type), and while signing in, held against their pictures. */
    private fun check(runs: List<Pair<String, Boolean>>, look: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            val name = "$theme-${if (english) "en" else "ru"}$look"
            start(theme, english)
            assertFalse("$name: the page fits the screen", scrolls())
            compare(name, out)?.let { wrong += it }
            signingIn()
            compare("$name-signing-in", out)?.let { wrong += it }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to sign-in/.
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() = check(RUNS)

    @Test
    @Config(fontScale = LARGER_TYPE)
    fun largerTypeIsDrawnAsRecorded() = check(listOf("light" to false), "-larger")

    /** On a small screen in the largest type the page is longer than the screen: it scrolls to the Google button. */
    @Test
    @Config(qualifiers = "w320dp-h480dp-xhdpi", fontScale = LARGEST_TYPE)
    fun aSmallScreenScrollsToTheButton() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        start("light", false)
        assertTrue("The page is longer than the screen", scrolls())
        val top = compare("small-largest-top", out)
        scrollToEnd()
        val wrong = listOfNotNull(top, compare("small-largest-end", out))
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each look, language and state, as `light-ru-signing-in.png`. */
        const val FOLDER = "sign-in"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
