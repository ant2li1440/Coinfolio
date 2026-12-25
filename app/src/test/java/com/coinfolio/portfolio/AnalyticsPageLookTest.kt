package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
 * The whole «Аналитика» page in the real MainActivity, as it is drawn: with the portfolio's chart calculated and
 * while it is, with the amounts hidden and before the portfolio is loaded, in the light and dark themes and in
 * English, every pixel of the window at the page's top and, for a page longer than the screen, at its end, and
 * where it compares the portfolio with Bitcoin and Ethereum once its chart is calculated, as recorded in
 * analytics-page/. The page drawn again (as when its chart is calculated) and the page given new prices
 * keep their place. The pictures were recorded while the page was a column of Views, so the page can be drawn
 * another way (as one Compose view) and shown to look the same. One was recorded again from the Compose page:
 * light-en-preparing-top, where the column of Views cut one pixel off the left of «Allocation»'s A (its view began
 * there); the page draws the letter whole.
 *
 * The app is HistoryScreen's: its prices and clock are fixed, so the pictures do not depend on today. The coins'
 * logos are not loaded (the loader is closed), so the coin table shows each coin's letter, as before a logo comes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class AnalyticsPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }
    private val fixture get() = screen.fixture

    /**
     * A state of the page: what is [set] over HistoryScreen's clear state, whether its chart's calculation is [held]
     * so it never answers, whether the page is longer than the screen ([long]: its end is recorded too), and whether
     * it has what comes with the chart ([counted]: the comparison with Bitcoin and Ethereum and the profit by months,
     * each recorded under the window's top).
     */
    private class Scene(
        val name: String,
        val set: Map<String, Any?> = emptyMap(),
        val held: Boolean = false,
        val long: Boolean = true,
        val counted: Boolean = false,
    )

    @After fun stop() = screen.stop()

    /** The app in [theme], in English or Russian, with no logos: a logo fetched would come at any time. */
    private fun start(theme: String, english: Boolean) {
        screen.start(theme, english)
        (fixture.get("logos") as CoinLogoLoader).close()
    }

    /** Opens «Аналитика» in [scene] as the navigation does, once its chart is calculated (or while it is). */
    private fun open(scene: Scene): View {
        screen.open(Page.ANALYTICS, null, scene.set, scene.held, ::settle)
        return fixture.activity.window.decorView
    }

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Whether the page scrolls: it is drawn as one Compose view. */
    private fun scrolls(): Boolean = (fixture.get("columnScroll") as ScrollState).maxValue > 0

    /** Scrolls the page to its end. */
    private fun scrollToEnd() {
        val page = fixture.get("columnScroll") as ScrollState
        page.dispatchRawDelta(page.maxValue.toFloat())
        settle()
    }

    /** Scrolls the page from its top until [text] is [UNDER_TOP] pixels under the window's top. */
    private fun scrollTo(root: View, text: String) {
        val shown = UiNodes.texts(root, true).firstOrNull { it.value == text }
        assertNotNull("«$text» is on the page", shown)
        (fixture.get("columnScroll") as ScrollState).dispatchRawDelta((shown!!.bounds.top - UNDER_TOP).toFloat())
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
        val differs = DrawnPictures.keepIfDifferent("AnalyticsPageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            for (scene in SCENES) wrong += compare(theme, english, scene, out)
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to analytics-page/.
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    /**
     * Draws [scene] in [theme] and holds its top (and what comes with the chart, and its end, if it is long) against
     * their pictures: what differs.
     */
    private fun compare(theme: String, english: Boolean, scene: Scene, out: File?): List<String> {
        start(theme, english)
        val root = open(scene)
        val name = "$theme-${if (english) "en" else "ru"}-${scene.name}"
        assertEquals("$name: longer than the screen", scene.long, scrolls())
        val wrong = mutableListOf(compare("$name-top", root, out))
        if (scene.counted) {
            for ((part, titles) in COUNTED) {
                scrollTo(root, if (english) titles.second else titles.first)
                wrong += compare("$name-$part", root, out)
            }
        }
        if (scene.long) {
            scrollToEnd()
            wrong += compare("$name-end", root, out)
        }
        return wrong.filterNotNull()
    }

    /** Where [text] is on screen: its top line. */
    private fun top(root: View, text: String): Int {
        val shown = UiNodes.texts(root).firstOrNull { it.value == text }
        assertNotNull("«$text» is on the page", shown)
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

    /** The page dragged up, so its chart's title is higher than where it was opened: where the title is now. */
    private fun dragged(root: View): Int {
        val top = top(root, CHART_TITLE)
        drag(root, DRAG_PX)
        val moved = top(root, CHART_TITLE)
        assertTrue("the drag moved the page up (from $top to $moved)", moved < top)
        return moved
    }

    @Test fun thePageDrawnAgainKeepsItsPlace() {
        start("light", false)
        val moved = dragged(open(SCENES.first()))
        // The chart was calculated or the account's figures changed: the page is drawn again.
        fixture.invoke("render")
        settle()
        assertEquals("drawn again where it was", moved, top(fixture.activity.window.decorView, CHART_TITLE))
    }

    @Test fun newPricesKeepThePlace() {
        start("light", false)
        val root = open(SCENES.first())
        val before = UiNodes.texts(root).map { it.value }
        val moved = dragged(root)
        // The prices are refreshed as the user asks for it, and the sources answer with bitcoin dearer.
        AppContainer.of(fixture.activity).replaceQuoteSources(Dearer)
        fixture.activity.services.quoteControls().refresh(true)
        screen.waitFor { screen.quotes().prices[HistoryScreen.COIN] == NEW_PRICE }
        settle()
        val now = fixture.activity.window.decorView
        assertNotEquals("the page shows the new prices", before, UiNodes.texts(now).map { it.value })
        assertEquals("shown where it was", moved, top(now, CHART_TITLE))
    }

    /** Quote sources that answer with HistoryScreen's prices, bitcoin's raised to [NEW_PRICE]. */
    private object Dearer : QuoteSources {
        override val providers = listOf(
            PriceProvider {
                CoinGeckoClient.MarketSnapshot(HistoryScreen.QUOTES + (HistoryScreen.COIN to NEW_PRICE), emptyMap())
            },
        )
        override fun fiatRates(): Map<String, Double> = throw IOException("offline")
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look, language and place (top or end). */
        const val FOLDER = "analytics-page"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /** The drag: from three quarters down the window, up by 600 pixels in 30 moves a frame apart, held 300 ms. */
        const val START_PART = 0.75f
        const val DRAG_PX = 600
        const val DRAG_STEPS = 30
        const val FRAME_MS = 16L
        const val HOLD_MS = 300L

        /**
         * What comes with the chart, as its pictures are called: its title in Russian and in English, and how far
         * under the window's top it is drawn.
         */
        val COUNTED = listOf(
            "compared" to ("Сравнение с BTC и ETH" to "Compared with BTC and ETH"),
            "months" to ("Прибыль по месяцам" to "Profit by month"),
        )
        const val UNDER_TOP = 300

        /** The title of the portfolio's chart, between the summary and the details. */
        const val CHART_TITLE = "История портфеля"

        /** Bitcoin's price after the prices change: up from 68 400. */
        const val NEW_PRICE = 71_000.0

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val SCENES = listOf(
            Scene("portfolio", counted = true),
            Scene("preparing", held = true),
            Scene("hidden", mapOf("balancesHidden" to true), long = false),
            Scene("loading", mapOf("purchasesLoaded" to false), long = false),
        )
    }
}
