package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.PAGE_PART_TAG
import com.coinfolio.portfolio.ui.kit.PageColumnView
import com.google.firebase.FirebaseApp
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.function.LongSupplier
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
 * The titles over the history on «Аналитика» («История портфеля») and on a coin's page («История»), and the note
 * «Аналитика» shows while the portfolio loads, in the real MainActivity, pixel for pixel as the screen shows them; in
 * the light and dark themes and in English. Each is recorded in titles/, so it can be drawn another way (by
 * Compose) and shown to look the same. A history panel with its title stands as far under the view over it as the
 * page placed the title before. «Аналитика» is drawn as one Compose view (PageColumnView): there the note is a part
 * of the page, and the title's line stands as far under the part over it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class PageTitlesLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private var controller: ActivityController<MainActivity>? = null
    private val fixture = ScreensVisualTest()

    /**
     * A page ([section], or the page of [coin]) with the portfolio [loaded] or not; [text] is what is compared. A
     * history panel with the title stands [gap] dp under the view over it on the page.
     */
    private class Scene(
        val name: String,
        val text: String,
        val section: String = "analytics",
        val coin: String? = null,
        val loaded: Boolean = true,
        val gap: Int = 0,
    )

    /** The app in [theme] and in English or Russian, signed in with the fixture's portfolio. */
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

    /**
     * The view that shows [text]: a text view, or the Compose view that draws it (alone, or with more: the history
     * panel).
     */
    private fun holding(view: View, text: String?): View? = when (view) {
        is TextView, is AbstractComposeView -> view.takeIf { UiNodes.texts(it).any { node -> node.value == text } }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { holding(view.getChildAt(it), text) }
        else -> null
    }

    /** The page of [scene], drawn once its chart is calculated. */
    private fun draw(scene: Scene) {
        fixture.set("purchasesLoaded", scene.loaded)
        fixture.set("balancesHidden", false)
        fixture.set("historicalHorizon", "1m")
        fixture.set("calculatedAnalytics", null)
        fixture.set("selectedSection", scene.section)
        fixture.set("assetHistoryCoin", null)
        fixture.set("selectedCoinId", null)
        if (scene.coin == null) {
            fixture.invoke("render")
        } else {
            fixture.invoke("openAsset", arrayOf(String::class.java), scene.coin)
        }
        settle()
        // The chart is calculated off the main thread, then the page is drawn again with it.
        waitFor { !onPage(I18n.tr(PREPARING)) }
        settle()
    }

    /** Whether [text] is on the page: on screen or where the page is scrolled to. */
    private fun onPage(text: String?): Boolean =
        UiNodes.texts(fixture.activity.window.decorView, whole = true).any { it.value == text }

    /** Draws [scene] and returns the view showing its text, as the screen shows it. */
    private fun show(scene: Scene): Bitmap {
        draw(scene)
        val text = I18n.tr(scene.text)
        (fixture.get("column") as PageColumnView?)?.let { return showPart(scene, it, text) }
        val shown = holding(fixture.get("content") as View, text)
        assertTrue("${scene.name}: «$text» on the page", shown != null)
        shown!!
        if (shown is HistoryPanel) {
            assertEquals("${scene.name}: ${scene.gap}dp under what is over it", dp(scene.gap), gapOver(shown))
        }
        // A history panel's title is its first line: from the spacing (KitSpaced) over its text to the spacing under
        // it. A note of its own is its whole view.
        val (top, height) = if (shown is HistoryPanel) titleLine(shown, text) else 0 to shown.height
        shown.requestRectangleOnScreen(Rect(0, top, shown.width, top + height), true)
        settle()
        val screen = drawn(fixture.activity.window.decorView)
        val at = IntArray(2).also { shown.getLocationOnScreen(it) }
        assertTrue("${scene.name}: the text is on screen", at[1] + top >= 0 && at[1] + top + height <= screen.height)
        return Bitmap.createBitmap(screen, at[0], at[1] + top, shown.width, height)
    }

    /**
     * [text] on [page], a page drawn as one Compose view, as the screen shows it: the page is scrolled so that it is
     * in the middle.
     */
    private fun showPart(scene: Scene, page: PageColumnView, text: String?): Bitmap {
        val before = line(scene, page, text)
        val top = IntArray(2).also { page.getLocationOnScreen(it) }[1]
        (fixture.get("columnScroll") as ScrollState).dispatchRawDelta(
            (before.centerY() - top - page.height / 2).toFloat(),
        )
        settle()
        val shown = line(scene, page, text)
        val screen = drawn(fixture.activity.window.decorView)
        assertTrue("${scene.name}: the text is on screen", shown.top >= top && shown.bottom <= top + page.height)
        return Bitmap.createBitmap(screen, shown.left, shown.top, shown.width(), shown.height())
    }

    /**
     * Where [text] is on screen on [page]: the whole part of the page that is a note, or a history panel's title line
     * (as [titleLine]), which stands [Scene.gap] dp under the part over it.
     */
    private fun line(scene: Scene, page: PageColumnView, text: String?): Rect {
        val said = UiNodes.texts(page, whole = true).filter { it.value == text }
        assertEquals("${scene.name}: «$text» on the page once", 1, said.size)
        val bounds = said[0].bounds
        val parts = UiNodes.tagged(page, PAGE_PART_TAG, whole = true)
        val index = parts.indexOfFirst { it.contains(bounds) }
        assertTrue("${scene.name}: «$text» in a part of the page", index >= 0)
        val part = parts[index]
        if (scene.gap == 0) return part
        val spacing = Math.round(SPACING_DP * page.resources.displayMetrics.density)
        val line = Rect(part.left, bounds.top - spacing, part.right, bounds.bottom + spacing)
        assertTrue("${scene.name}: a part over the title", index > 0)
        val gap = line.top - parts[index - 1].bottom
        assertEquals("${scene.name}: ${scene.gap}dp under the part over it", dp(scene.gap), gap)
        return line
    }

    /** Where the line of [title] starts in [panel] and how tall it is, with the spacing over and under its text. */
    private fun titleLine(panel: HistoryPanel, title: String?): Pair<Int, Int> {
        val y = IntArray(2).also { panel.getLocationOnScreen(it) }[1]
        val spacing = Math.round(SPACING_DP * panel.resources.displayMetrics.density)
        val text = UiNodes.texts(panel).first { it.value == title }.bounds
        return text.top - y - spacing to text.height() + 2 * spacing
    }

    /** How far [view] stands under the view over it on the page. */
    private fun gapOver(view: View): Int {
        val page = view.parent as ViewGroup
        return view.top - page.getChildAt(page.indexOfChild(view) - 1).bottom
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
        val kept = DrawnPictures.keepIfDifferent("PageTitlesLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyTitleIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) {
                val name = "$theme-${if (english) "en" else "ru"}-${scene.name.replace(' ', '-')}"
                compare(name, scene, out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to titles/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        /** Where the pictures are recorded: one for each text, look and language, as `light-ru-coin-title.png`. */
        const val FOLDER = "titles"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        const val WAIT_STEPS = 1000
        const val WAIT_MS = 10L

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)

        const val PREPARING = "Подготавливаем историю…"

        /** A note (KitSpaced) has this much space over and under its text. */
        const val SPACING_DP = 5

        val SCENES = listOf(
            Scene("analytics loading", "Загружаем портфель…", loaded = false),
            Scene("analytics title", "История портфеля", gap = 22),
            Scene("coin title", "История", section = "portfolio", coin = "bitcoin", gap = 20),
        )
    }
}
