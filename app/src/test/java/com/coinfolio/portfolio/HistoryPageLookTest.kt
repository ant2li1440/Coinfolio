package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Companion.COIN
import com.coinfolio.portfolio.HistoryScreen.Page
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The whole «История» page in the real MainActivity, as it is drawn: the portfolio's history and a coin's, with the
 * chart calculated and while it is, in the light and dark themes and in English, every pixel of the window at the
 * page's top and, for a page longer than the screen, at its end, as recorded in history-page/. The page drawn again
 * (as when its chart is calculated or the prices change) keeps its place; opened again, it starts at its top. The
 * pictures were recorded while the page was a column of Views, so the page can be drawn another way (as one Compose
 * view) and shown to look the same.
 *
 * The app is HistoryScreen's: its prices and clock are fixed, so the pictures do not depend on today.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HistoryPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen()
    private val fixture get() = screen.fixture

    /**
     * A state of the page: whose history it is ([coin], null for the portfolio's), whether its chart's calculation
     * is [held] so it never answers, and whether the page is longer than the screen ([long]: its end is recorded too).
     */
    private class Scene(val name: String, val coin: String?, val held: Boolean = false, val long: Boolean = true)

    @After fun stop() = screen.stop()

    /** Opens the history of [scene] as the navigation does, once its chart is calculated (or while it is). */
    private fun open(scene: Scene): View {
        screen.open(Page.HISTORY, scene.coin, emptyMap(), scene.held, ::settle)
        // The scrollbar of a page of Views, drawn over its right edge as it moves and fading after, is not drawn: it
        // is not part of the page, and whether it shows depends on how long ago it moved.
        (fixture.get("scroll") as View?)?.isVerticalScrollBarEnabled = false
        return fixture.activity.window.decorView
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Whether the page scrolls, whatever draws it: a scroll of Views or a Compose page. */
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

    /** Holds [root] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, root: View, out: File?): String? {
        val drawn = drawn(root)
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) }
            ?: return "$name: not recorded"
        val differs = DrawnPictures.keepIfDifferent("HistoryPageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            for (scene in SCENES) wrong += compare(theme, english, scene, out)
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to history-page/.
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Draws [scene] in [theme] and holds its top (and its end, if it is long) against their pictures: what differs. */
    private fun compare(theme: String, english: Boolean, scene: Scene, out: File?): List<String> {
        screen.start(theme, english)
        val root = open(scene)
        val name = "$theme-${if (english) "en" else "ru"}-${scene.name}"
        assertEquals("$name: longer than the screen", scene.long, scrolls())
        val top = compare("$name-top", root, out)
        if (!scene.long) return listOfNotNull(top)
        scrollToEnd()
        return listOfNotNull(top, compare("$name-end", root, out))
    }

    /** Where the page's title (its heading) is on screen: its top line. */
    private fun titleTop(root: View, scene: Scene): Int {
        val title = if (scene.coin == null) PORTFOLIO_TITLE else COIN_TITLE
        val shown = UiNodes.texts(root).firstOrNull { it.value == title }
        assertNotNull("«$title» is on the page", shown)
        return shown!!.bounds.top
    }

    /**
     * A finger drags the page up by [distance] pixels and stops before it lets go, so the page does not fling on: the
     * page moves as a drag moves it, whatever draws it.
     */
    private fun drag(root: View, distance: Int) {
        val x = root.width / 2f
        val from = root.height * START_PART
        val down = SystemClock.uptimeMillis()
        var time = down
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from)
        for (step in 1..DRAG_STEPS) {
            time += FRAME_MS
            send(MotionEvent.ACTION_MOVE, from - distance * step / DRAG_STEPS.toFloat())
        }
        time += HOLD_MS
        send(MotionEvent.ACTION_MOVE, from - distance)
        send(MotionEvent.ACTION_UP, from - distance)
        settle()
    }

    @Test fun thePageDrawnAgainKeepsItsPlace() {
        for (scene in SCENES.filter { it.long }) {
            screen.start("light", false)
            val root = open(scene)
            val top = titleTop(root, scene)
            drag(root, DRAG_PX)
            val moved = titleTop(root, scene)
            assertTrue("${scene.name}: the drag moved the page up (from $top to $moved)", moved < top)
            // The chart was calculated or the prices changed: the page is drawn again.
            fixture.invoke("render")
            settle()
            val again = titleTop(fixture.activity.window.decorView, scene)
            assertEquals("${scene.name}: drawn again where it was", moved, again)
        }
    }

    @Test fun thePageOpenedAgainStartsAtItsTop() {
        for (scene in SCENES.filter { it.long }) {
            screen.start("light", false)
            var root = open(scene)
            val top = titleTop(root, scene)
            drag(root, DRAG_PX)
            assertTrue("${scene.name}: the drag moved the page up", titleTop(root, scene) < top)
            fixture.set("assetHistoryCoin", null)
            fixture.set("selectedSection", "portfolio")
            fixture.invoke("render")
            settle()
            root = open(scene)
            assertEquals("${scene.name}: opened again at its top", top, titleTop(root, scene))
        }
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look, language and place (top or end). */
        const val FOLDER = "history-page"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /** The drag: from three quarters down the window, up by 1200 pixels in 30 moves a frame apart, held 300 ms. */
        const val START_PART = 0.75f
        const val DRAG_PX = 1200
        const val DRAG_STEPS = 30
        const val FRAME_MS = 16L
        const val HOLD_MS = 300L

        const val PORTFOLIO_TITLE = "История портфеля"
        const val COIN_TITLE = "История · BTC"

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val SCENES = listOf(
            Scene("portfolio", null),
            Scene("coin", COIN),
            Scene("preparing", null, held = true, long = false),
        )
    }
}
