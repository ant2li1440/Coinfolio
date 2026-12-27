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
import androidx.lifecycle.ViewModelProvider
import com.coinfolio.portfolio.HistoryScreen.Page
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.PriceSource
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.asset.AssetTab
import com.coinfolio.portfolio.ui.asset.AssetViewModel
import com.coinfolio.portfolio.ui.kit.PAGE_FOOT_TAG
import com.coinfolio.portfolio.ui.kit.PAGE_TAG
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The whole page of a coin in the real MainActivity, as it is drawn: bitcoin's «Обзор» with its chart calculated and
 * while it is, its «Операции», with the amounts hidden and before the portfolio is loaded, a coin sold out
 * (dogecoin), bitcoin with what the portfolio's exchange holds of it, and a coin that exchange holds alone (BNB,
 * never bought), in the light and dark themes and in English, every pixel of the window at the page's top and, for a
 * page longer than the screen, at its end, as
 * recorded in coin-page/. The page drawn again (as when its chart is
 * calculated), the page given new prices and the page whose tab is changed keep their place; a tab shorter than the
 * screen is shown from its top. The pictures are
 * recorded while the page is a column of Views, so the page can be drawn another way (as one Compose view) and shown
 * to look the same.
 *
 * The app is HistoryScreen's: its prices and clock are fixed, so the pictures do not depend on today. The coins'
 * logos are not loaded (the loader is closed), so a coin's sign is its letter, as before a logo comes, and the coin's
 * artwork is the theme's first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class CoinPageLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screen = HistoryScreen { compose.mainClock.advanceTimeByFrame() }
    private val fixture get() = screen.fixture

    /**
     * A state of the page: the page of [coin] with what is [set] over HistoryScreen's clear state, on its [tab],
     * whether its chart's calculation is [held] so it never answers, and whether the page is longer than the screen
     * ([long]: its end is recorded too). In the states named [COUNTED] and [ALONE] the fixture's Binance is counted
     * in the open portfolio; in the others it is counted in another one, as the fixture has it.
     */
    private class Scene(
        val name: String,
        val coin: String = HistoryScreen.COIN,
        val set: Map<String, Any?> = emptyMap(),
        val tab: AssetTab = AssetTab.OVERVIEW,
        val held: Boolean = false,
        val long: Boolean = true,
    )

    @After fun stop() = screen.stop()

    /**
     * The app in [theme], in English or Russian, with no logos (a logo fetched would come at any time) and the same
     * artwork each time, the first of the theme's (each launch picks one at random).
     */
    private fun start(theme: String, english: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        LivingArt.setMode(app, LivingArt.MODE_FIXED)
        LivingArt.setFixed(app, null)
        screen.start(theme, english)
        (fixture.get("logos") as CoinLogoLoader).close()
    }

    private fun model() = ViewModelProvider(fixture.activity)[AssetViewModel::class.java]

    /** Opens the page of [scene] as the navigation does, once its chart is calculated (or while it is), on its tab. */
    private fun open(scene: Scene): View {
        val counted = scene.name == COUNTED || scene.name == ALONE
        if (counted) Exchanges.setBook(RuntimeEnvironment.getApplication(), Exchanges.BINANCE, null)
        screen.open(Page.COIN, scene.coin, scene.set, scene.held, ::settle)
        if (scene.tab != AssetTab.OVERVIEW) {
            // As the tab's option does: the tab is chosen and the page drawn again.
            model().tab = scene.tab
            fixture.invoke("render")
            settle()
        }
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
        val differs = DrawnPictures.keepIfDifferent("CoinPageLookTest-$name", recorded, drawn) != null
        return if (differs) "$name: drawn differently" else null
    }

    @Test fun everyStateOfThePageIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            for (scene in SCENES) wrong += compare(theme, english, scene, out)
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to coin-page/.
        assertEquals("Pages not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Draws [scene] in [theme] and holds its top (and its end, if it is long) against their pictures: what differs. */
    private fun compare(theme: String, english: Boolean, scene: Scene, out: File?): List<String> {
        start(theme, english)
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

    @Test fun thePageDrawnAgainKeepsItsPlace() {
        start("light", false)
        val moved = dragged(open(SCENES.first()), CHART_TITLE, DRAG_PX)
        // The chart was calculated or the account's figures changed: the page is drawn again.
        fixture.invoke("render")
        settle()
        assertEquals("drawn again where it was", moved, top(fixture.activity.window.decorView, CHART_TITLE))
    }

    @Test fun newPricesKeepThePlace() {
        start("light", false)
        val root = open(SCENES.first())
        val before = UiNodes.texts(root).map { it.value }
        val moved = dragged(root, CHART_TITLE, DRAG_PX)
        // The prices are refreshed as the user asks for it, and the sources answer with bitcoin dearer.
        AppContainer.of(fixture.activity).replaceQuoteSources(Dearer)
        fixture.activity.services.quoteControls().refresh(true)
        screen.waitFor { screen.quotes().prices[HistoryScreen.COIN] == NEW_PRICE }
        settle()
        val now = fixture.activity.window.decorView
        assertNotEquals("the page shows the new prices", before, UiNodes.texts(now).map { it.value })
        assertEquals("shown where it was", moved, top(now, CHART_TITLE))
    }

    /** Where a price came from is kept with it, and not said on the page: «Данные и источники» names the sources. */
    @Test fun aRefreshedPriceDoesNotSayWhereItCameFrom() {
        start("light", false)
        open(SCENES.first())
        AppContainer.of(fixture.activity).replaceQuoteSources(Quoted)
        fixture.activity.services.quoteControls().refresh(true)
        screen.waitFor { screen.quotes().sources[HistoryScreen.COIN] == PriceSource.COINGECKO }
        settle()
        val said = UiNodes.texts(fixture.activity.window.decorView, whole = true).map { it.value }
        assertTrue(said.toString(), said.none { it.startsWith("Источник") || "CoinGecko" in it })
    }

    /**
     * «Купить» and «Операция» are in sight at the bottom of the screen however far the page is scrolled and on both
     * its tabs, under the page and not over it; the page left, they go.
     */
    @Test fun buyAndOperationStayAtTheBottomOfTheScreen() {
        start("light", false)
        val root = open(SCENES.first())
        fun button(name: String) = UiNodes.find(root, name)
        fun places() = listOf("Купить", "Операция").map { button(it)!!.bounds }
        val opened = places()
        assertEquals("Side by side", opened[0].top to opened[0].bottom, opened[1].top to opened[1].bottom)
        val below = root.height - opened[0].bottom
        assertTrue("At the bottom of the screen: $below px below", below < opened[0].height())
        assertTrue("Under the page", UiNodes.tagged(root, PAGE_TAG).single().bottom <= opened[0].top)
        scrollToEnd()
        assertEquals("However far it is scrolled", opened, places())
        model().tab = AssetTab.OPERATIONS
        fixture.invoke("render")
        settle()
        assertEquals("On «Операции» too", opened, places())
        assertEquals("Each once", 1, UiNodes.all(root, whole = true).count { it.description == "Купить" })
        assertTrue(button("Операция")!!.click())
        settle()
        assertEquals("BTC · Операция", UiDialogs.title(ShadowDialog.getLatestDialog()))
        fixture.set("selectedCoinId", null)
        fixture.invoke("render")
        settle()
        assertEquals("Not on another page", null, button("Купить"))
        assertEquals(emptyList<Any>(), UiNodes.tagged(root, PAGE_FOOT_TAG))
    }

    @Test fun theTabsStayWhereTheyWereWhenTheTabIsChanged() {
        start("light", false)
        // Fees enough for bitcoin's «Операции» to be longer than the screen, as its «Обзор» is.
        @Suppress("UNCHECKED_CAST")
        val operations = fixture.get("balanceOperations") as MutableList<Portfolio.BalanceOperation>
        for (day in 1..FEES) {
            val date = "2026-06-%02d".format(day)
            operations += Portfolio.BalanceOperation("fee-$day", HistoryScreen.COIN, "fee", -FEE, date, "")
        }
        fixture.set("calculatedHoldings", null)
        val root = open(SCENES.first())
        val moved = dragged(root, OPERATIONS, TAB_DRAG_PX)
        tap(OPERATIONS_TAB)
        assertEquals("the operations are shown", AssetTab.OPERATIONS, model().tab)
        assertTrue("longer than the screen", scrolls())
        assertEquals("the tabs are where they were", moved, top(fixture.activity.window.decorView, OPERATIONS))
        tap(OVERVIEW_TAB)
        assertEquals("the overview is shown", AssetTab.OVERVIEW, model().tab)
        assertEquals("the tabs are still there", moved, top(fixture.activity.window.decorView, OPERATIONS))
    }

    @Test fun aTabShorterThanTheScreenIsShownFromItsTop() {
        start("light", false)
        val root = open(SCENES.first())
        val opened = top(root, OPERATIONS)
        dragged(root, OPERATIONS, TAB_DRAG_PX)
        tap(OPERATIONS_TAB)
        assertEquals("the operations are shown", AssetTab.OPERATIONS, model().tab)
        assertEquals("shorter than the screen", false, scrolls())
        assertEquals("the tabs are where the page opened", opened, top(fixture.activity.window.decorView, OPERATIONS))
    }

    /** Taps the control described as [description], as a finger does, and runs what is due. */
    private fun tap(description: String) {
        val control = UiNodes.find(fixture.activity.window.decorView, description)
        assertNotNull("«$description» is on screen", control)
        assertTrue("«$description» is tapped", control!!.click())
        settle()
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

    /** Quote sources that answer with HistoryScreen's prices, each from CoinGecko as of [QUOTED_AT]. */
    private object Quoted : QuoteSources {
        override val providers = listOf(
            PriceProvider {
                val prices = HistoryScreen.QUOTES
                CoinGeckoClient.MarketSnapshot(prices, emptyMap(), prices.mapValues { PriceSource.COINGECKO },
                    prices.mapValues { QUOTED_AT })
            },
        )
        override fun fiatRates(): Map<String, Double> = throw IOException("offline")
    }

    private companion object {
        /** 12 December 2026, 10:15:30 UTC. */
        const val QUOTED_AT = 1_797_070_530_123L

        /** Where the pictures are recorded: one for each state, look, language and place (top or end). */
        const val FOLDER = "coin-page"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /**
         * The drag: from three quarters down the window, up by 600 pixels (by 300 to keep the tabs on screen) in 30
         * moves a frame apart, held 300 ms.
         */
        const val START_PART = 0.75f
        const val DRAG_PX = 600
        const val TAB_DRAG_PX = 300
        const val DRAG_STEPS = 30
        const val FRAME_MS = 16L
        const val HOLD_MS = 300L

        /** The title of the coin's chart, between its figures and its buttons. */
        const val CHART_TITLE = "История"

        /** The second tab's label, and the tabs' options as a screen reader says them. */
        const val OPERATIONS = "Операции"
        const val OPERATIONS_TAB = "Вкладка: Операции"
        const val OVERVIEW_TAB = "Вкладка: Обзор"

        /** The fees added for a long «Операции»: one a day in June, of [FEE] bitcoin each. */
        const val FEES = 20
        const val FEE = 0.0001

        /** Bitcoin's price after the prices change: up from 68 400. */
        const val NEW_PRICE = 71_000.0

        /** The state with «На биржах»: the exchange holds 0.31 BTC. */
        const val COUNTED = "exchanges"

        /** The state of a coin the exchange holds alone: 1.2 BNB, never bought. */
        const val ALONE = "alone"

        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
        val SCENES = listOf(
            Scene("overview"),
            Scene("preparing", held = true, long = false),
            Scene("operations", tab = AssetTab.OPERATIONS, long = false),
            Scene("hidden", set = mapOf("balancesHidden" to true), long = false),
            Scene("loading", set = mapOf("purchasesLoaded" to false), long = false),
            Scene("sold", coin = "dogecoin"),
            Scene(COUNTED),
            Scene(ALONE, coin = HistoryScreen.WATCHED),
        )
    }
}
