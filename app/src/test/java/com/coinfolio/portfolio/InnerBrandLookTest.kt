package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.LongSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * The «Coinfolio» row at the top of the pages other than the home page and «Аналитика» (PageHeader.addBrand), in
 * the real MainActivity, whole and pixel for pixel as the screen shows it: on «История портфеля» (the theme switch,
 * search, the portfolio's menu and the eye), on a page reached from the portfolio («Другие активы»: the theme
 * switch and the eye) and signed out (the theme switch only). In the light and dark themes (the switch shows the sun
 * or the moon), in English and in larger type. Each is recorded in inner-brand/, so the row can be drawn another way
 * (by Compose) and shown to look the same. Each of its buttons is 48dp square, as large as a finger needs, and a
 * theme change spreads from the middle of its theme switch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class InnerBrandLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /** A page: the [section] shown, or the signed-out page when [signedIn] is false; its row has [buttons]. */
    private class Scene(
        val name: String,
        val buttons: Int,
        val section: String = "portfolio",
        val signedIn: Boolean = true,
    )

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio or signed out. */
    private fun start(theme: String, english: Boolean, signedIn: Boolean) {
        controller?.pause()?.stop()?.destroy()
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        I18n.use(english)
        AuroraTheme.setMode(app, theme)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller!!.get()
        if (!signedIn) return
        fixture.seed()
        // The charts are calculated anew each hour: with their clock held, a new hour does not recalculate them.
        val now = System.currentTimeMillis()
        fixture.set("chartClock", LongSupplier { now })
    }

    /** The activity goes and what it left scheduled runs (see PageHeadingTest). */
    @After fun stop() {
        controller?.pause()?.stop()?.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        I18n.use(false)
    }

    /**
     * Runs the main thread until [ready], in real time: the history is read and calculated off it, and the page
     * is drawn again a moment after the calculation answers (so the main thread's clock moves on too).
     */
    private fun waitFor(ready: () -> Boolean) {
        var waited = 0
        while (!ready() && waited++ < WAIT_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(WAIT_MS))
            Thread.sleep(WAIT_MS)
        }
        assertTrue("Ready in time", ready())
    }

    /** The view that shows [text]: a text view, or the Compose view that draws it (alone, or with more). */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The page of [scene], drawn once its chart (if it has one) is calculated. */
    private fun draw(scene: Scene) {
        if (scene.signedIn) {
            fixture.set("purchasesLoaded", true)
            fixture.set("balancesHidden", false)
            fixture.set("selectedSection", scene.section)
            fixture.set("assetHistoryCoin", null)
            fixture.set("selectedCoinId", null)
            fixture.invoke("render")
        }
        settle()
        // A chart is calculated off the main thread, then the page is drawn again with it.
        waitFor { holding(fixture.get("content") as View, I18n.tr(PREPARING)) == null }
        settle()
    }

    /** The «Coinfolio» row of [scene], drawn. */
    private fun row(scene: Scene): View {
        val content = fixture.get("content") as ViewGroup
        val title = holding(content, BRAND)
        assertTrue("${scene.name}: «$BRAND» on the page", title != null)
        // The row the title is in (a text view's row of Views), or the Compose view that draws the whole row.
        val row = if (title is TextView) title.parent as View else title!!
        assertTrue("${scene.name}: the row heads the page", content.indexOfChild(row) == 0)
        return row
    }

    /** Draws [scene] and returns its «Coinfolio» row, as the screen shows it. */
    private fun show(scene: Scene): Bitmap {
        draw(scene)
        val row = row(scene)
        // Each of its buttons is as large as a finger needs: 48dp each way.
        val controls = UiNodes.all(row)
        assertEquals("${scene.name}: its buttons", scene.buttons, controls.size)
        for (control in controls) {
            val size = control.bounds.width() to control.bounds.height()
            assertEquals("${scene.name}: «${control.description}» is 48dp square", dp(BUTTON_DP) to dp(BUTTON_DP), size)
        }
        row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), true)
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { row.getLocationOnScreen(it) }
        assertTrue("${scene.name}: the row is on screen", at[1] >= 0 && at[1] + row.height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1], row.width, row.height)
    }

    /** [value] dp in whole pixels, as ViewKit.dp. */
    private fun dp(value: Int) = maxOf(1, Math.round(value * fixture.activity.resources.displayMetrics.density))

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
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
        val kept = DrawnPictures.keepIfDifferent("InnerBrandLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    /** Draws [scenes] in each of [runs] ([look] names the type) and holds each against its recorded picture. */
    private fun check(runs: List<Pair<String, Boolean>>, scenes: List<Scene>, look: String = "") {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in runs) {
            for (scene in scenes) {
                start(theme, english, scene.signedIn)
                val name = "$theme-${if (english) "en" else "ru"}$look-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to inner-brand/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun everyRowIsDrawnAsRecorded() = check(RUNS, SCENES)

    /** A theme change spreads from the middle of the row's theme switch, wherever the row puts it. */
    @Test fun theNewThemeSpreadsFromTheSwitch() {
        for (scene in SCENES) {
            start("light", false, scene.signedIn)
            draw(scene)
            val activity = fixture.activity
            val shell = activity.services.frame().appShell
            val reveal = activity.look.themeReveal(shell)
            assertNotNull("${scene.name}: the screen before the change is kept", reveal)
            val switch = UiNodes.find(row(scene), SWITCH_TO_DARK)
            assertNotNull("${scene.name}: the theme switch", switch)
            val base = IntArray(2).also { shell.getLocationOnScreen(it) }
            assertEquals("${scene.name}: across", switch!!.bounds.exactCenterX() - base[0], reveal!!.x, HALF_PIXEL)
            assertEquals("${scene.name}: down", switch.bounds.exactCenterY() - base[1], reveal.y, HALF_PIXEL)
            reveal.release()
        }
    }

    @Test
    @Config(fontScale = LARGER_TYPE)
    fun largerTypeIsDrawnAsRecorded() = check(listOf("light" to false), SCENES, "-larger")

    private companion object {
        /** Where the pictures are recorded: one for each page, look and language, as `light-ru-history.png`. */
        const val FOLDER = "inner-brand"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val BRAND = "Coinfolio"
        const val BUTTON_DP = 48
        const val PREPARING = "Подготавливаем историю…"
        const val SWITCH_TO_DARK = "Включить тёмную тему"
        const val HALF_PIXEL = 0.5f

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        const val LARGER_TYPE = 1.3f

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        val SCENES = listOf(
            Scene("history", buttons = 4, section = "history"),
            Scene("other", buttons = 2, section = "other"),
            Scene("signed out", buttons = 1, signedIn = false),
        )
    }
}
