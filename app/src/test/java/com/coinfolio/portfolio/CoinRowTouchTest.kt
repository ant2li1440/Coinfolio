package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.PageColumnView
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.COIN_DIVIDER_TAG
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.time.Duration
import java.util.function.IntFunction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

/**
 * A coin row under a finger, as the home page lays it out: put down, the row shows it is pressed (its ripple) and
 * shrinks a little; lifted, it grows back and opens its coin; a finger that slides off and is cancelled opens nothing.
 * What a screen reader says of the row is said by the row itself.
 *
 * The press is checked as it is drawn, so the row can be a View or Compose alike: the divider under the row reaches
 * its left edge, and held, the row shrinks away from it, so the page shows there. Robolectric does not draw a ripple,
 * so the ripple is checked as the platform holds it: pressed while the finger is down, let go after.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the press can be seen
class CoinRowTouchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val model = PortfolioViewModel(SavedStateHandle(), AppContainer.of(activity).settings)
        .apply { sort = PortfolioAnalytics.SORT_SHARE }
    private val buys = listOf(
        Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
        Portfolio.Purchase("p2", "ethereum", 2.0, 3000.0, "2025-10-01", 6000.0),
    )
    private val quotes = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)
    private val opened = mutableListOf<String>()

    /** The long portfolio's list the rows are shown in, or null: they are in the page's column. */
    private var list: RowsList? = null

    @Before fun start() {
        I18n.use(false)
        motion.start()
    }

    @After fun close() {
        motion.stop()
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
        I18n.use(false)
    }

    private fun rows(kit: ViewKit) = PortfolioRows(activity, kit, motion, object : PortfolioRows.Host {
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
        override fun screenRoot(): View = activity.window.decorView
        override fun scrollIdle() = true
        override fun openAsset(coin: String) { opened += coin }
        override fun render() = Unit
    })

    /**
     * The rows on screen, in the page's column or [inList], the long portfolio's list; the first, Bitcoin (the larger
     * share), is returned as a screen reader finds it: it is [said] first.
     */
    private fun firstRow(inList: Boolean = false, said: String = "Позиция 1."): UiNodes.Node {
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
            .apply { setPalette(AuroraTheme.light()) }
        val parts = mutableListOf<PagePart>()
        if (inList) {
            val rowsList = LazyRows(activity, 0) { _, _ -> }
            list = rowsList
            rows(kit).addTo(parts)
            rowsList.setTop(parts, Rect())
            activity.setContentView(rowsList.view())
        } else {
            rows(kit).addTo(parts)
            activity.setContentView(PageColumnView(activity, parts, Rect(), ScrollState(0)))
        }
        settle()
        return UiNodes.all(activity.window.decorView).single { it.description.startsWith(said) }
    }

    /** The window as it is drawn now. */
    private fun drawn(): Bitmap {
        val root = activity.window.decorView
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /**
     * Where a press shows on [row]: a blank spot inside it, near its top, where the page shows; and the left end of
     * the divider under it, at the row's edge.
     */
    private fun spots(row: UiNodes.Node): Pair<Point, Point> {
        val bounds = row.bounds
        val blank = Point(bounds.left + bounds.width() * 2 / BLANK_PARTS, bounds.top + bounds.height() / BLANK_PARTS)
        val divider = UiNodes.tagged(activity.window.decorView, COIN_DIVIDER_TAG).first { it.top >= row.bounds.top }
        return blank to Point(row.bounds.left + 2, divider.top)
    }

    private fun Bitmap.at(spot: Point) = getPixel(spot.x, spot.y)

    /**
     * Runs what is due, with the clocks moved on so the row's motion ends, and a press on the scrolling page shows
     * (it waits a tap's time to tell a tap from a scroll, on Compose's clock).
     */
    private fun settle() {
        repeat(SETTLE_STEPS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
            compose.mainClock.advanceTimeBy(STEP_MS)
        }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A finger [action] at ([x], [y]) in the window, as the screen sends it. */
    private fun touch(action: Int, x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(at, at, action, x, y, 0)
        activity.window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Where the screen is, in the window: the activity's content starts under the status bar. */
    private fun inWindow(onScreen: Int, axis: Int): Float {
        val window = IntArray(2).also { activity.window.decorView.getLocationOnScreen(it) }
        return (onScreen - window[axis]).toFloat()
    }

    private fun centre(row: UiNodes.Node) = inWindow(row.bounds.centerX(), 0) to inWindow(row.bounds.centerY(), 1)

    @Test
    fun aTapPressesTheRowAndOpensItsCoin() = tapped(firstRow())

    /** In the long portfolio's list a row is pressed and opens its coin just the same. */
    @Test
    fun aTapOnARowInTheLongListPressesItAndOpensItsCoin() = tapped(firstRow(inList = true))

    /** Taps [row]: held, it shrinks; lifted, it grows back and opens its coin. */
    private fun tapped(row: UiNodes.Node) {
        assertTrue("a screen reader finds the row and what it opens", row.description.endsWith(". Открыть актив"))
        val (page, edge) = spots(row)
        val (x, y) = centre(row)
        val rest = drawn()
        assertNotEquals("the divider reaches the row's edge", rest.at(page), rest.at(edge))

        touch(MotionEvent.ACTION_DOWN, x, y)
        settle()
        assertEquals("held, the row shrinks away from its edge: the page shows there", rest.at(page), drawn().at(edge))
        assertEquals("held, its ripple is pressed", 1, UiRipples.pressed(row.holder))

        touch(MotionEvent.ACTION_UP, x, y)
        settle()
        assertEquals("lifted, the row grows back", rest.at(edge), drawn().at(edge))
        assertEquals("lifted, the ripple lets go", 0, UiRipples.pressed(row.holder))
        assertEquals(listOf("bitcoin"), opened)
    }

    /**
     * Whether a held row shrinks is asked at the touch, as AuroraMotion.press asked it: motion turned off after the
     * rows were made, a held row keeps its size, and still ripples and opens its coin.
     */
    @Test
    fun withMotionTurnedOffAHeldRowKeepsItsSize() {
        val row = firstRow()
        motion.setEnabled(false)
        val edge = spots(row).second
        val (x, y) = centre(row)
        val rest = drawn()

        touch(MotionEvent.ACTION_DOWN, x, y)
        settle()
        assertEquals("held, the row keeps its size", rest.at(edge), drawn().at(edge))
        assertEquals("held, its ripple is pressed all the same", 1, UiRipples.pressed(row.holder))

        touch(MotionEvent.ACTION_UP, x, y)
        settle()
        assertEquals(listOf("bitcoin"), opened)
    }

    /** Motion turned on after the rows were made, a held row shrinks. */
    @Test
    fun withMotionTurnedOnAHeldRowShrinks() {
        motion.setEnabled(false)
        val row = firstRow()
        motion.setEnabled(true)
        val (page, edge) = spots(row)
        val (x, y) = centre(row)
        val rest = drawn()

        touch(MotionEvent.ACTION_DOWN, x, y)
        settle()
        assertEquals("held, the row shrinks away from its edge: the page shows there", rest.at(page), drawn().at(edge))

        touch(MotionEvent.ACTION_CANCEL, x, y)
        settle()
        assertEquals("let go, the row is back as it was", rest.at(edge), drawn().at(edge))
    }

    /** In English a screen reader hears the row in English, as it hears the rest of the page. */
    @Test
    fun inEnglishTheRowIsSaidInEnglish() {
        I18n.use(true)
        val row = firstRow(inList = true, said = "Position 1.")
        assertTrue(row.description, row.description.startsWith("Position 1. Bitcoin, BTC. Value "))
        assertTrue(row.description, row.description.endsWith(". Open asset"))
    }

    @Test
    fun aCancelledTouchOpensNothing() {
        val row = firstRow()
        val edge = spots(row).second
        val (x, y) = centre(row)
        val rest = drawn()

        touch(MotionEvent.ACTION_DOWN, x, y)
        settle()
        assertEquals("held, its ripple is pressed", 1, UiRipples.pressed(row.holder))
        touch(MotionEvent.ACTION_CANCEL, x, y)
        settle()
        assertEquals("the row is back as it was", rest.at(edge), drawn().at(edge))
        assertEquals("cancelled, the ripple lets go", 0, UiRipples.pressed(row.holder))
        assertEquals(emptyList<String>(), opened)
    }

    private companion object {
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L

        /** The blank spots are a fifth of the way down the row, and two fifths of the way across. */
        const val BLANK_PARTS = 5
    }
}
