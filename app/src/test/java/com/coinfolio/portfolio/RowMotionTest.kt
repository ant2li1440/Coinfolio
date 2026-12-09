package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import com.coinfolio.portfolio.ui.portfolio.PortfolioViewModel
import java.time.Duration
import java.util.function.IntFunction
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

    /** By share Ethereum comes first, by rank Bitcoin: a new sort swaps the two rows. */
    private val buys = listOf(
        Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0),
        Portfolio.Purchase("p2", "ethereum", 20.0, 3000.0, "2025-10-01", 60000.0),
    )
    private val quotes = mapOf("bitcoin" to 68400.0, "ethereum" to 3140.0)

    /** The long portfolio's list the rows are shown in, or null: they are in the page's column. */
    private var list: RowsList? = null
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
        override fun showRows(count: Int, makeRow: IntFunction<View>) { list?.setRows(count, makeRow, 0) }
        override fun screenRoot(): View = activity.window.decorView
        override fun scrollIdle() = true
        override fun openAsset(coin: String) = Unit
        override fun render() = rows.refresh()
    }

    /** Puts the rows on screen, in the page's column or [inList], the long portfolio's list, and lays them out. */
    private fun show(inList: Boolean) {
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity).apply { close() }) { false }
            .apply { setPalette(AuroraTheme.light()) }
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (inList) {
            val rowsList = LazyRows(activity, column, 0) { _, _ -> }
            list = rowsList
            activity.setContentView(rowsList.view())
        } else {
            activity.setContentView(column)
        }
        rows = PortfolioRows(activity, kit, motion, host())
        rows.addTo(column)
        laidOut()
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
     * Runs frame after frame, until the rows' motion has ended. Compose is not waited for: with the choreographer
     * paused, a frame it waits for would never come.
     */
    private fun settle() {
        repeat(SETTLE_STEPS) {
            compose.mainClock.advanceTimeByFrame()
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

    /** Where each coin row is on screen, top first. */
    private fun places(): List<Rect> = UiNodes.all(activity.window.decorView)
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

    private fun sliding(inList: Boolean) {
        show(inList)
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

    @Test fun theFirstRowsEnter() = entering(inList = false)

    @Test fun theFirstRowsOfTheLongListEnter() = entering(inList = true)

    @Test fun afterANewSortTheRowsSlideToTheirPlaces() = sliding(inList = false)

    @Test fun afterANewSortTheRowsOfTheLongListSlideToTheirPlaces() = sliding(inList = true)

    private companion object {
        const val FRAME_MS = 16L
        const val SETTLE_STEPS = 10
        const val STEP_MS = 50L

        /** The pixels at the foot of a row left out of a comparison: its divider is drawn there, or not. */
        const val DIVIDER_ROOM = 4

        /** More than an entering row is drawn lower by (5 dp): what is this near a row's edges may be its neighbour. */
        const val ENTERING_ROOM_DP = 6
    }
}
