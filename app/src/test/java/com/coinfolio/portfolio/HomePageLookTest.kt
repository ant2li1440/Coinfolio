package com.coinfolio.portfolio

import android.content.Context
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
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.domain.Portfolio
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Duration
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The whole home page in the real MainActivity, as it is drawn: the portfolio's top over its picture, its figures,
 * «Что произошло сегодня», «Другие активы», the assets and the sections under them; with the amounts hidden, before
 * the portfolio is loaded, with the search open, and for a long portfolio (more than twelve coins), whose coins are a
 * list of rows; in the light and dark themes and in English, every pixel of the window at the page's top and at its
 * end, as recorded in home-page/. The page drawn again and the page given new prices keep their place, a long
 * portfolio's list too. The pictures are recorded while the page is a column of Views (a long portfolio's, a list
 * that holds the column), so the page can be drawn another way (as one Compose view) and shown to look the same.
 *
 * The app is HistoryScreen's: its prices and clock are fixed, so the pictures do not depend on today. The coins'
 * logos are not loaded (the loader is closed), so a coin's sign is its letter, as before a logo comes; the picture
 * at the top is the theme's first; Binance's balances were taken at the time of the prices. The window is in touch
 * mode, as on a phone in a hand (see HomeFooterTest). A scrollbar is not drawn: it is not part of the page, and
 * whether it shows depends on how long ago the page moved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class HomePageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen()
    private val fixture get() = screen.fixture

    /**
     * A state of the page: what is [set] over HistoryScreen's clear state, the search open with [query] in it (closed
     * when null), the portfolio made [longer] by ten coins, and whether the page is longer than the screen ([long]:
     * its end is recorded too).
     */
    private class Scene(
        val name: String,
        val set: Map<String, Any?> = emptyMap(),
        val query: String? = null,
        val longer: Boolean = false,
        val long: Boolean = true,
    )

    @After fun stop() {
        screen.stop()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    /**
     * The app in [theme], in English or Russian, with no logos (a logo fetched would come at any time) and the same
     * pictures each time, the first of the theme's (each launch picks one at random), in a window in touch mode.
     */
    private fun start(theme: String, english: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        LivingArt.setMode(app, LivingArt.MODE_FIXED)
        LivingArt.setFixed(app, null)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        screen.start(theme, english)
        (fixture.get("logos") as CoinLogoLoader).close()
        fixedBalances()
    }

    /** Binance's balances as the fixture keeps them, taken at the time of the prices (the fixture takes them now). */
    private fun fixedBalances() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(EXCHANGES, Context.MODE_PRIVATE)
        val taken = JSONObject(prefs.getString(BINANCE, null)!!).put("at", HistoryScreen.QUOTE_TIME)
        prefs.edit().putString(BINANCE, taken.toString()).commit()
    }

    /**
     * Ten more coins, once: with the fixture's, the home page lists them in a list of rows. The portfolio's figures,
     * worked out for the scenes before, are worked out again.
     */
    private fun longer() {
        @Suppress("UNCHECKED_CAST")
        val buys = fixture.get("purchases") as MutableList<Portfolio.Purchase>
        if (buys.any { it.id == "m0" }) return
        for ((i, coin) in MORE.withIndex()) buys += Portfolio.Purchase("m$i", coin, 1.0, 10.0, "2026-01-05", 10.0)
        fixture.invoke("forgetFigures")
    }

    /** Opens the home page of [scene] as the navigation does, with the cursor nowhere. */
    private fun open(scene: Scene): View {
        if (scene.longer) longer()
        val model = fixture.activity.models.portfolioModel()
        model.query = scene.query ?: ""
        model.searchVisible = scene.query != null
        screen.open(Page.HOME, null, scene.set, false, ::settle)
        fixture.activity.window.decorView.findFocus()?.clearFocus()
        settle()
        (fixture.get("scroll") as View?)?.isVerticalScrollBarEnabled = false
        list()?.view()?.isVerticalScrollBarEnabled = false
        return fixture.activity.window.decorView
    }

    /** The list of rows that holds a long portfolio's page; null for a page drawn otherwise. */
    private fun list() = fixture.get("rowsList") as RowsList?

    /** Runs what is due, with the clock moved on so a page's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Whether the page scrolls, whatever draws it: a list of rows, a scroll of Views or a Compose page. */
    private fun scrolls(): Boolean {
        val list = list()
        val scroll = fixture.get("scroll") as ScrollView
        return when {
            list != null -> list.canScroll(1) || list.canScroll(-1)
            fixture.get("column") != null -> (fixture.get("columnScroll") as ScrollState).maxValue > 0
            else -> scroll.getChildAt(0).height > scroll.height - scroll.paddingTop - scroll.paddingBottom
        }
    }

    /** Scrolls the page to its end, whatever draws it. */
    private fun scrollToEnd() {
        val list = list()
        val page = fixture.get("columnScroll") as ScrollState?
        when {
            list != null -> {
                var steps = 0
                while (list.canScroll(1) && steps++ < SCROLL_STEPS) {
                    list.scrollBy(list.view().height)
                    settle()
                }
            }
            fixture.get("column") != null -> page!!.dispatchRawDelta(page.maxValue.toFloat())
            else -> {
                // A ScrollView keeps a place past its end to its end (a place far past it would overflow its sum).
                val scroll = fixture.get("scroll") as ScrollView
                scroll.scrollTo(0, scroll.getChildAt(0).height)
            }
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
        val differs = DrawnPictures.keepIfDifferent("HomePageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            start(theme, english)
            for (scene in SCENES) wrong += compare(theme, english, scene, out)
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to home-page/.
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Draws [scene] in [theme] and holds its top (and its end, if it is long) against their pictures: what differs. */
    private fun compare(theme: String, english: Boolean, scene: Scene, out: File?): List<String> {
        val root = open(scene)
        val name = "$theme-${if (english) "en" else "ru"}-${scene.name}"
        assertEquals("$name: longer than the screen", scene.long, scrolls())
        val top = compare("$name-top", root, out)
        if (!scene.long) return listOfNotNull(top)
        scrollToEnd()
        return listOfNotNull(top, compare("$name-end", root, out))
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

    /** The page dragged up by [distance], so [text] is higher than where it was opened: where [text] is now. */
    private fun dragged(root: View, text: String, distance: Int): Int {
        val top = top(root, text)
        drag(root, distance)
        val moved = top(root, text)
        assertTrue("the drag moved the page up (from $top to $moved)", moved < top)
        return moved
    }

    /** The page of [scene] dragged, then drawn again (as when the account's figures change): it stays where it was. */
    private fun assertDrawnAgainInPlace(scene: Scene, text: String) {
        start("light", false)
        val moved = dragged(open(scene), text, DRAG_PX)
        fixture.invoke("render")
        settle()
        assertEquals("drawn again where it was", moved, top(fixture.activity.window.decorView, text))
    }

    @Test fun thePageDrawnAgainKeepsItsPlace() = assertDrawnAgainInPlace(SCENES.first(), ASSETS)

    @Test fun aLongPortfolioDrawnAgainKeepsItsPlace() = assertDrawnAgainInPlace(LONG, LONG_TRACKED)

    @Test fun newPricesKeepThePlace() {
        start("light", false)
        val root = open(SCENES.first())
        val before = UiNodes.texts(root).map { it.value }
        val moved = dragged(root, ASSETS, DRAG_PX)
        // The prices are refreshed as the user asks for it, and the sources answer with bitcoin dearer.
        AppContainer.of(fixture.activity).replaceQuoteSources(Dearer)
        fixture.activity.services.quoteControls().refresh(true)
        screen.waitFor { screen.quotes().prices[HistoryScreen.COIN] == NEW_PRICE }
        settle()
        val now = fixture.activity.window.decorView
        assertNotEquals("the page shows the new prices", before, UiNodes.texts(now).map { it.value })
        assertEquals("shown where it was", moved, top(now, ASSETS))
    }

    /** Quote sources that answer with HistoryScreen's prices, bitcoin's raised to [NEW_PRICE]. */
    private object Dearer : QuoteSources {
        override fun markets(ids: Set<String>) =
            CoinGeckoClient.MarketSnapshot(HistoryScreen.QUOTES + (HistoryScreen.COIN to NEW_PRICE), emptyMap())
        override fun exchangePrices(ids: Set<String>): Map<String, Double> = emptyMap()
        override fun fiatRates(): Map<String, Double> = throw IOException("offline")
    }

    private companion object {
        /** Where the pictures are recorded: one for each state, look, language and place (top or end). */
        const val FOLDER = "home-page"

        /** Where the exchanges' last balances are kept, and Binance's. */
        const val EXCHANGES = "coinfolio_exchanges_v1"
        const val BINANCE = "snapshot/binance"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /** How many screens a long portfolio's list is scrolled at most to reach its end. */
        const val SCROLL_STEPS = 20

        /** The drag: from three quarters down the window, up by 600 pixels in 30 moves a frame apart, held 300 ms. */
        const val START_PART = 0.75f
        const val DRAG_PX = 600
        const val DRAG_STEPS = 30
        const val FRAME_MS = 16L
        const val HOLD_MS = 300L

        /** The heading over the coins; and a coin of a long portfolio's list, on screen before and after the drag. */
        const val ASSETS = "Активы"
        const val LONG_TRACKED = "Bitcoin"

        /** Bitcoin's price after the prices change: up from 68 400. */
        const val NEW_PRICE = 71_000.0

        /** The coins added for a long portfolio, as HomeFooterLookTest adds them. */
        val MORE = listOf(
            "tether", "binancecoin", "ripple", "usd-coin", "cardano",
            "tron", "avalanche-2", "polkadot", "sui", "litecoin",
        )

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val LONG = Scene("long", longer = true)
        val SCENES = listOf(
            Scene("portfolio"),
            Scene("hidden", set = mapOf("balancesHidden" to true)),
            Scene("loading", set = mapOf("purchasesLoaded" to false), long = false),
            Scene("search", query = "eth"),
            LONG,
        )
    }
}
