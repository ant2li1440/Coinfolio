package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The search on the home page of the real MainActivity, whole and pixel for pixel as the screen shows it: all that is
 * between the heading «Активы» and the first coin — the label and the field, empty with its hint and with a coin's
 * name typed. In the light and dark themes and in English, and with the system's type made larger. The field does not
 * have the cursor (a blinking cursor would make the pictures differ by when they are taken). Each is recorded in
 * home-search/, so the search can be drawn another way (by Compose) and shown to look the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomeSearchLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** A state of the search: what is typed in it. */
    private class Scene(val name: String, val query: String)

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
    }

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio (bitcoin and ether). */
    private fun start(theme: String, english: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        fixture.seed()
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The view that shows [text] on its own: a text view, or the Compose view that draws it. */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is ComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The part of the page's [content] column that holds [text]. */
    private fun part(content: ViewGroup, text: String): View {
        var part = holding(content, I18n.tr(text) ?: text) ?: error("«$text» is not on the page")
        while (part.parent !== content) part = part.parent as View
        return part
    }

    /**
     * The home page with the search open and [scene]'s text in it, the cursor elsewhere; returns what is between the
     * heading «Активы» and the first coin, the whole width of the page, as the screen shows it.
     */
    private fun show(scene: Scene): Bitmap {
        val model = fixture.activity.models.portfolioModel()
        model.query = scene.query
        model.searchVisible = true
        fixture.set("selectedSection", "portfolio")
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        settle()
        fixture.activity.window.decorView.findFocus()?.clearFocus()
        settle()
        val content = fixture.get("content") as ViewGroup
        val top = part(content, "Активы").bottom
        val bottom = part(content, if (scene.query == "eth") "Ethereum" else "Bitcoin").top
        // The page scrolled, as far as it goes, so the search is at the top of what the page shows; without the page's
        // scroll bar, which fades in its own time and is not part of the search.
        val scroll = content.parent as ScrollView
        scroll.isVerticalScrollBarEnabled = false
        scroll.scrollTo(0, top)
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { content.getLocationOnScreen(it) }
        val shown = IntArray(2).also { scroll.getLocationOnScreen(it) }
        val inView = at[1] + top >= shown[1] && at[1] + bottom <= shown[1] + scroll.height
        assertTrue("${scene.name}: the search is in what the page shows (not under the tabs)", inView)
        return Bitmap.createBitmap(screen, at[0], at[1] + top, content.width, bottom - top)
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

    /** Draws [scene] and holds it against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, scene: Scene, out: File?): String? {
        val drawn = show(scene)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("HomeSearchLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    private fun assertDrawnAsRecorded(runs: List<Pair<String, Boolean>>, type: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$type$theme-${if (english) "en" else "ru"}-${scene.name}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-search/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyStateIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS)

    @Config(fontScale = LARGER_TYPE)
    @Test
    fun largerTypeIsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-130-")

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE)
    @Test
    fun largestTypeOnAndroid14IsDrawnAsRecorded() = assertDrawnAsRecorded(RUNS.take(1), "type-200-android-14-")

    private companion object {
        /** Where the pictures are recorded: one for each state, look and language, as `light-ru-empty.png`. */
        const val FOLDER = "home-search"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L

        const val LARGER_TYPE = 1.3f
        const val LARGEST_TYPE = 2f
        const val ANDROID_14 = 34

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(Scene("empty", ""), Scene("typed", "eth"))
    }
}
