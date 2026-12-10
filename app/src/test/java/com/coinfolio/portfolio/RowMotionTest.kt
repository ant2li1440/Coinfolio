package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.PageColumnView
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.time.Duration
import java.util.function.IntFunction
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/**
 * The coin rows of the home page in motion, as they are drawn, in the page's column and in the long portfolio's list
 * alike: the first rows enter (drawn a little lower and fainter, then in place), and after a new sort each row slides
 * from where it was to its new place.
 *
 * Robolectric's choreographer is paused, as a device's is between frames: a frame comes only when the clock is moved
 * on, so the first frame of a motion can be drawn before the motion moves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the motion can be seen
class RowMotionTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
        .apply { sort = PortfolioAnalytics.SORT_SHARE }

    /** The coins held: at first [TWO], whose two rows a new sort swaps. */
    private var buys = TWO

    /** Whether the page is still, as PortfolioRows.Host.scrollIdle tells. */
    private var still = true

    /** The screen shown, as PortfolioRows.Host.screenRoot tells; null: the activity's window. */
    private var screen: View? = null
    private val quotes = PRICES

    /** The long portfolio's list the rows are shown in, or null: they are in the page's column. */
    private var list: RowsList? = null

    /** The page drawn as one Compose view, which scrolls the rows; null while the rows are in the list. */
    private var page: View? = null

    /** How far [page] is scrolled. */
    private var pageScroll: ScrollState? = null
    private lateinit var rows: PortfolioRows

    @Before fun start() {
        ShadowChoreographer.setPaused(true)
        I18n.use(false)
        motion.start()
    }

    @After fun close() {
        // First the choreographer runs again and a frame comes: a frame asked for while it was paused holds back
        // what is queued after it, and waiting for Compose to be idle would wait for ever.
        ShadowChoreographer.setPaused(false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        motion.stop()
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun host() = object : PortfolioRows.Host {
        override fun amountsHidden() = false
        override fun ledgerReady() = true
        override fun snapshot(): PortfolioAnalytics.Snapshot =
            PortfolioAnalytics.calculate(Portfolio.holdings(buys), quotes, emptyMap())
        override fun model() = model
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun quotes() = quotes
        override fun history(coin: String): BalanceRecorder.AssetHistoryState? = null
        override fun privateMessage(message: String) = message
        override fun list(): RowsList? = list
        override fun showRows(count: Int, makeRow: IntFunction<DrawnRow>) { list?.setRows(count, makeRow, 0) }
        override fun screenRoot(): View = screen ?: activity.window.decorView
        override fun scrollIdle() = still
        override fun openAsset(coin: String) = Unit
        override fun render() = rows.refresh()
    }

    private fun px(dp: Int) = (dp * activity.resources.displayMetrics.density).roundToInt()

    /**
     * Puts the rows on screen, a part of the page, which scrolls, or [inList], in the long portfolio's list under the
     * page's parts, and lays them out. Over the rows the page has a blank [headerDp] tall, as the home page has its
     * header.
     */
    private fun show(inList: Boolean, headerDp: Int = 0) {
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
            .apply { setPalette(AuroraTheme.light()) }
        val parts = ArrayList<PagePart>()
        if (headerDp > 0) parts += BlankPart(headerDp, HEADER)
        list = if (inList) LazyRows(activity, 0) { _, _ -> } else null
        rows = PortfolioRows(activity, kit, motion, host())
        rows.addTo(parts)
        val shown = list?.let {
            it.setTop(parts, Rect())
            it.view()
        } ?: PageColumnView(activity, parts, Rect(), ScrollState(0).also { pageScroll = it }).also { page = it }
        // Under a bar, as on the home page: a row's place on screen is not its place in the column or the list.
        activity.setContentView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(View(activity), LinearLayout.LayoutParams(MATCH_PARENT, px(BAR_DP)))
                addView(shown, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            },
        )
        laidOut()
    }

    /** Scrolls the page [px] down, as far as it goes. */
    private fun scrollPage(px: Int) {
        pageScroll!!.dispatchRawDelta(px.toFloat())
    }

    /**
     * Runs what is queued and one frame, as a device does: Compose recomposes, then the window is laid out. Motion
     * that starts in this frame has not moved yet.
     */
    private fun laidOut() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
    }

    /**
     * Runs frame after frame, until the rows' motion has ended: Compose's clock, which moves the rows, and the main
     * looper's go on together. Compose is not waited for: with the choreographer paused, a frame it waits for would
     * never come.
     */
    private fun settle() {
        repeat(SETTLE_STEPS) {
            compose.mainClock.advanceTimeBy(STEP_MS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
        }
    }

    /** The window as it is drawn with the rows made again without motion: each row at rest in its place. */
    private fun atRest(): Bitmap {
        motion.stop()
        rows.refresh()
        laidOut()
        return drawn()
    }

    /**
     * The window as it is drawn now. It is drawn twice and the second picture kept: Compose views bring what they
     * show up to date when they are drawn, and Robolectric draws nothing by itself.
     */
    private fun drawn(): Bitmap {
        val root = activity.window.decorView
        fun picture() = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            .also { root.draw(Canvas(it)) }
        picture()
        return picture()
    }

    /**
     * Where each coin row is on screen, top first, also those of the page beyond the screen's edge (the list has only
     * rows on screen).
     */
    private fun places(): List<Rect> = UiNodes.all(activity.window.decorView, whole = page != null)
        .filter { it.description.startsWith("Позиция ") }
        .map { it.bounds }
        .sortedBy { it.top }

    /** What [picture] shows in [place], without its last pixels, where a row's divider may be. */
    private fun shown(picture: Bitmap, place: Rect): List<Int> =
        pixels(picture, Rect(place.left, place.top, place.right, place.bottom - DIVIDER_ROOM))

    /**
     * What [picture] shows in the middle of [place], away from its top and foot: an entering row above, drawn a
     * little lower, reaches no further than these.
     */
    private fun middle(picture: Bitmap, place: Rect): List<Int> {
        val room = (ENTERING_ROOM_DP * activity.resources.displayMetrics.density).toInt()
        return pixels(picture, Rect(place.left, place.top + room, place.right, place.bottom - room))
    }

    /** How far down [place] [picture] first shows something other than the page's colour at its corner, in px. */
    private fun firstInk(picture: Bitmap, place: Rect): Int {
        val page = picture.getPixel(place.left, place.top)
        val row = (place.top until place.bottom).first { y ->
            (place.left until place.right).any { x -> picture.getPixel(x, y) != page }
        }
        return row - place.top
    }

    private fun pixels(picture: Bitmap, area: Rect): List<Int> = IntArray(area.width() * area.height()).also {
        picture.getPixels(it, 0, area.width(), area.left, area.top, area.width(), area.height())
    }.toList()

    private fun entering(inList: Boolean) {
        show(inList)
        val first = drawn()
        settle()
        val places = places()
        assertEquals(2, places.size)
        val rest = drawn()
        for ((index, place) in places.withIndex()) {
            assertFalse("entering, row ${index + 1} is not yet in place", middle(first, place) == middle(rest, place))
        }
        assertTrue("then the rows are at rest", rest.sameAs(atRest()))
    }

    /**
     * After a new sort each row slides from where it was to its new place. The rows may be far down the page: under a
     * header [headerDp] tall, the page scrolled [scrollDp].
     */
    private fun sliding(inList: Boolean, headerDp: Int = 0, scrollDp: Int = 0) {
        show(inList, headerDp)
        if (scrollDp > 0) {
            scrollPage(px(scrollDp))
            laidOut()
        }
        settle()
        val places = places()
        val before = drawn()
        rows.selectSort(PortfolioAnalytics.SORT_RANK)
        laidOut()
        val moving = drawn()
        for ((index, place) in places.withIndex()) {
            assertEquals("sliding, row ${index + 1} starts where it was", shown(before, place), shown(moving, place))
        }
        settle()
        val after = drawn()
        for ((index, place) in places.withIndex()) {
            assertTrue("then row ${index + 1} shows another coin", shown(before, place) != shown(after, place))
        }
        assertTrue("then the rows are at rest in their new places", after.sameAs(atRest()))
    }

    /** Of ten rows the first [ENTERING] enter, one after another; those under them are simply there. */
    private fun sevenEnter(inList: Boolean) {
        buys = TEN
        show(inList)
        val first = drawn()
        settle()
        val rest = drawn()
        val places = places()
        assertEquals(TEN.size, places.size)
        for ((index, place) in places.withIndex()) {
            assertEquals("row ${index + 1} enters", index < ENTERING, middle(first, place) != middle(rest, place))
        }
        // The first row is drawn lower at first, by 5 dp, give or take a pixel its faint edge leaves out.
        val lower = firstInk(first, places[0]) - firstInk(rest, places[0])
        assertTrue("the first row is drawn $lower px lower", lower in px(ENTER_LIFT_DP) - 1..px(ENTER_LIFT_DP))
    }

    /** While the page scrolls, the first rows do not enter: they are simply there. */
    private fun stillWhileScrolling(inList: Boolean) {
        still = false
        show(inList)
        val first = drawn()
        settle()
        assertTrue("the first frame shows the rows at rest", first.sameAs(drawn()))
    }

    /** With motion turned off the rows are in place from the first frame, and after a new sort too. */
    private fun stillWithoutMotion(inList: Boolean) {
        motion.setEnabled(false)
        show(inList)
        val first = drawn()
        settle()
        assertTrue("the first frame shows the rows at rest", first.sameAs(drawn()))
        val before = drawn()
        rows.selectSort(PortfolioAnalytics.SORT_RANK)
        laidOut()
        val sorted = drawn()
        settle()
        assertFalse("the rows changed places", before.sameAs(sorted))
        assertTrue("and are there from the first frame", sorted.sameAs(drawn()))
    }

    /** After a new sort a row that moves further than a slide goes is in its new place at once, as are the others. */
    private fun farMovesJump(inList: Boolean) {
        buys = FOUR
        show(inList)
        settle()
        val before = drawn()
        rows.selectSort(PortfolioAnalytics.SORT_RANK)
        laidOut()
        val moved = drawn()
        settle()
        val after = drawn()
        assertFalse("the first and the last row changed places", before.sameAs(after))
        assertTrue("and are there from the first frame", moved.sameAs(after))
    }

    /** When another screen comes before the rows sorted anew are drawn, they are in their new places at once. */
    private fun stillOnAnotherScreen(inList: Boolean) {
        show(inList)
        settle()
        val before = drawn()
        rows.selectSort(PortfolioAnalytics.SORT_RANK)
        screen = View(activity)
        laidOut()
        val moved = drawn()
        settle()
        val after = drawn()
        assertFalse("the rows changed places", before.sameAs(after))
        assertTrue("and are there from the first frame", moved.sameAs(after))
    }

    /** Before a new page, AuroraMotion.beforeReplace puts entering rows at rest at once. */
    private fun restWhenReplaced(inList: Boolean) {
        show(inList)
        val first = drawn()
        motion.beforeReplace()
        laidOut()
        val replaced = drawn()
        settle()
        val rest = drawn()
        assertFalse("the rows were entering", first.sameAs(rest))
        assertTrue("then at rest at once", replaced.sameAs(rest))
    }

    @Test fun theFirstRowsEnter() = entering(inList = false)

    @Test fun theFirstRowsOfTheLongListEnter() = entering(inList = true)

    @Test fun afterANewSortTheRowsSlideToTheirPlaces() = sliding(inList = false)

    @Test fun afterANewSortTheRowsOfTheLongListSlideToTheirPlaces() = sliding(inList = true)

    @Test fun afterANewSortTheRowsFarDownThePageSlideToTheirPlaces() =
        sliding(inList = false, headerDp = TALL_HEADER_DP, scrollDp = SCROLL_DP)

    @Test fun onlyTheFirstSevenRowsEnter() = sevenEnter(inList = false)

    @Test fun onlyTheFirstSevenRowsOfTheLongListEnter() = sevenEnter(inList = true)

    @Test fun withMotionTurnedOffTheRowsStayStill() = stillWithoutMotion(inList = false)

    @Test fun withMotionTurnedOffTheRowsOfTheLongListStayStill() = stillWithoutMotion(inList = true)

    @Test fun aRowMovedFarIsInItsNewPlaceAtOnce() = farMovesJump(inList = false)

    @Test fun aRowOfTheLongListMovedFarIsInItsNewPlaceAtOnce() = farMovesJump(inList = true)

    @Test fun whileThePageScrollsTheRowsStayStill() = stillWhileScrolling(inList = false)

    @Test fun whileTheLongListScrollsItsRowsStayStill() = stillWhileScrolling(inList = true)

    @Test fun sortedOnAnotherScreenTheRowsStayStill() = stillOnAnotherScreen(inList = false)

    @Test fun sortedOnAnotherScreenTheRowsOfTheLongListStayStill() = stillOnAnotherScreen(inList = true)

    @Test fun aNewPagePutsTheRowsAtRest() = restWhenReplaced(inList = false)

    @Test fun aNewPagePutsTheRowsOfTheLongListAtRest() = restWhenReplaced(inList = true)

    /** Rows that come on screen after the first frame, as the long list is scrolled, are simply there. */
    @Test fun rowsScrolledOnScreenDoNotEnter() {
        buys = TEN
        show(inList = true, headerDp = TALL_HEADER_DP)
        settle()
        val before = places().size
        list!!.scrollBy(px(SCROLL_DP))
        laidOut()
        val scrolled = drawn()
        assertTrue("rows came on screen", places().size > before + 2)
        settle()
        assertTrue("and are at rest", scrolled.sameAs(drawn()))
    }

    /**
     * Of the first rows only those on screen enter: rows under the screen's edge, scrolled on screen while the row
     * above still enters, are simply there.
     */
    @Test fun rowsUnderTheEdgeOfThePageDoNotEnter() {
        buys = TEN
        show(inList = false, headerDp = TALL_HEADER_DP)
        val bottom = UiNodes.screenBounds(page!!).bottom
        val under = places().map { it.top >= bottom }
        scrollPage(px(SCROLL_DP))
        laidOut()
        val scrolled = drawn()
        settle()
        val rest = drawn()
        val places = places()
        assertFalse("the row on screen at first enters", middle(scrolled, places[0]) == middle(rest, places[0]))
        val came = places.filterIndexed { index, place -> under[index] && place.bottom <= bottom }
        assertTrue("rows came on screen", came.size > 2)
        for ((index, place) in came.withIndex()) {
            val label = "row ${index + 1} of those come on screen is at rest"
            assertEquals(label, middle(rest, place), middle(scrolled, place))
        }
    }

    /**
     * After a new sort only rows that were on screen slide, and only to places on screen: a row coming from under the
     * screen's edge, and one going there, are in their new places at once.
     */
    @Test fun rowsFromOrToUnderTheEdgeOfThePageAreInTheirNewPlacesAtOnce() {
        show(inList = false, headerDp = TALL_HEADER_DP)
        settle()
        val bottom = UiNodes.screenBounds(page!!).bottom
        // The second row just under the edge: by rank the two rows change places.
        scrollPage(places()[1].top - bottom)
        laidOut()
        assertEquals("one row on screen", 1, places().count { it.top < bottom })
        val before = drawn()
        rows.selectSort(PortfolioAnalytics.SORT_RANK)
        laidOut()
        val moved = drawn()
        settle()
        val after = drawn()
        assertFalse("the rows on screen changed", before.sameAs(after))
        assertTrue("and are in their new places from the first frame", moved.sameAs(after))
    }

    private companion object {
        const val FRAME_MS = 16L
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L

        /** The pixels at the foot of a row left out of a comparison: its divider is drawn there, or not. */
        const val DIVIDER_ROOM = 4

        /** More than an entering row is drawn lower by (5 dp): what is this near a row's edges may be its neighbour. */
        const val ENTERING_ROOM_DP = 6

        /** How many of the first rows enter, and how much lower they are drawn at first. */
        const val ENTERING = 7
        const val ENTER_LIFT_DP = 5

        /** The bar over the long list, and a header that leaves room for about one row under it. */
        const val BAR_DP = 40
        const val TALL_HEADER_DP = 780
        const val SCROLL_DP = 400

        const val HEADER = "header"

        /** [amount] of [coin], bought a tenth cheaper than it is now. */
        private fun buy(coin: String, amount: Double): Portfolio.Purchase {
            val price = PRICES.getValue(coin) * BOUGHT_AT
            return Portfolio.Purchase(coin, coin, amount, price, "2025-10-01", amount * price)
        }

        const val BOUGHT_AT = .9

        val PRICES = mapOf(
            "bitcoin" to 68400.0, "ethereum" to 3140.0, "solana" to 150.0, "chainlink" to 20.0, "cardano" to .8,
            "polkadot" to 7.0, "litecoin" to 90.0, "ripple" to .6, "dogecoin" to .2, "tron" to .15,
        )

        /** By share Ethereum comes first, by rank Bitcoin. */
        val TWO = listOf(
            Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
            Portfolio.Purchase("p2", "ethereum", 20.0, 3000.0, "2025-10-01", 60000.0),
        )

        /**
         * By share Solana, Chainlink, Ethereum, Bitcoin; by rank, with no ranks known, by name: the other way round.
         * Bitcoin and Solana move three rows, further than a row slides; Chainlink and Ethereum stay.
         */
        val FOUR = listOf(buy("solana", 100.0), buy("chainlink", 500.0), buy("ethereum", 2.0), buy("bitcoin", .05))

        /** Ten coins, by share in this order. */
        val TEN = listOf(
            buy("bitcoin", 1.0), buy("ethereum", 10.0), buy("solana", 100.0), buy("litecoin", 100.0),
            buy("polkadot", 1000.0), buy("chainlink", 300.0), buy("cardano", 5000.0), buy("ripple", 5000.0),
            buy("dogecoin", 10000.0), buy("tron", 10000.0),
        )
    }
}
