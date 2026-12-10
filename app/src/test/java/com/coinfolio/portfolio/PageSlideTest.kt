package com.coinfolio.portfolio

import android.animation.TimeInterpolator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.kit.PAGE_TAG
import com.coinfolio.portfolio.ui.kit.PageColumn
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.PageView
import com.coinfolio.portfolio.ui.kit.RevealsTop
import com.coinfolio.portfolio.ui.nav.BottomBar
import java.time.Duration
import java.util.function.BooleanSupplier
import kotlin.math.abs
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
 * A page coming on screen, as AuroraMotion moves it: drawn a little below its place (above it, going back) from its
 * first frame, it slides into its place; its top row is revealed apart while it slides. Without motion, or once the
 * screen is replaced, the page is in its place at once; so is a top row put at rest while it is revealed.
 *
 * Robolectric's choreographer is paused, as a device's is between frames: a frame comes only when the clock is moved
 * on, so the first frame of a motion can be seen before the motion moves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so how opaque the top row is drawn can be seen
class PageSlideTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private lateinit var page: PageView

    /** The page's top row, laid out already [height] tall, as the page tells it to motion, and its reveals. */
    private class Top(private val height: Int) : RevealsTop {
        val reveals = ArrayList<Pair<Float, Int>>()
        override fun reveal(tallest: Int, still: BooleanSupplier, alpha: Float, millis: Int, easing: TimeInterpolator) {
            if (height <= tallest && still.asBoolean) reveals += alpha to millis
        }
        override fun settle() = Unit
    }

    /** The page's top row: [heightDp] tall, black all over, tagged [TOP]. */
    private class BlackRow(private val heightDp: Int) : PagePart {
        @Composable
        override fun Content() = Box(Modifier.fillMaxWidth().height(heightDp.dp).background(BLACK).testTag(TOP))
    }

    @Before fun start() {
        ShadowChoreographer.setPaused(true)
        motion.start()
        page = partsView(activity, listOf(BlackRow(ROW_DP), BlankPart(PART_DP, PART)))
        // Under a bar, as a page is under the screen's top: the part's place on screen is not its place on the page.
        activity.setContentView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(View(activity), LinearLayout.LayoutParams(MATCH_PARENT, px(BAR_DP)))
                addView(page, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            },
        )
        laidOut()
    }

    @After fun close() {
        // First the choreographer runs again and a frame comes: a frame asked for while it was paused holds back
        // what is queued after it, and waiting for Compose to be idle would wait for ever.
        ShadowChoreographer.setPaused(false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        motion.stop()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun px(dp: Int) = (dp * activity.resources.displayMetrics.density).roundToInt()

    /**
     * Runs what is queued and one frame, as a device does: Compose recomposes, then the window is laid out and
     * drawn. Motion that starts in this frame has not moved yet.
     */
    private fun laidOut() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
    }

    /** Runs frames for [millis] ms: Compose's clock, which slides the page, and the main looper's go on together. */
    private fun run(millis: Long) {
        repeat((millis / STEP_MS).toInt()) {
            compose.mainClock.advanceTimeBy(STEP_MS)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
        }
    }

    /** [expected] and [actual] pixels are no more than [slack] apart: where a slide's pixel falls is rounded. */
    private fun assertEquals(message: String, expected: Int, actual: Int, slack: Int) =
        assertTrue("$message: $actual, not $expected", abs(actual - expected) <= slack)

    /** How far below its place the page's top row is drawn on screen, in pixels (above, if negative). */
    private fun drawnBelow(): Int {
        val at = IntArray(2).also { page.getLocationOnScreen(it) }
        return UiNodes.tagged(page, TOP, whole = true).single().top - at[1]
    }

    /**
     * How opaque the page's top row is drawn now, 0 to 255: the page is drawn alone, over nothing. It is drawn twice
     * and the second picture kept: a Compose view brings what it shows up to date when it is drawn.
     */
    private fun topOpacity(): Int {
        fun picture() = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            .also { page.draw(Canvas(it)) }
        picture()
        return Color.alpha(picture().getPixel(page.width / 2, px(ROW_DP) / 2))
    }

    @Test fun aPageComingOnScreenIsDrawnBelowItsPlaceFromItsFirstFrameThenSlidesIntoIt() {
        motion.navigateCompose(page, Top(px(ROW_DP)), FORWARD_DP)
        assertEquals("Below its place as soon as it is told", px(FORWARD_DP).toFloat(), page.slide.offsetPx, 1f)
        laidOut()
        assertEquals("Drawn below its place in its first frame", px(FORWARD_DP), drawnBelow(), ONE_PX)
        run(HALF_MS)
        val half = drawnBelow()
        assertTrue("On its way: $half", half in 1 until px(FORWARD_DP))
        run(SLIDE_MS)
        assertEquals("In its place", 0, drawnBelow())
        assertFalse(page.slide.moving)
    }

    @Test fun aPageGoneBackToIsDrawnAboveItsPlaceThenSlidesIntoIt() {
        motion.navigateCompose(page, Top(px(ROW_DP)), BACK_DP)
        laidOut()
        assertEquals("Drawn above its place in its first frame", px(BACK_DP), drawnBelow(), ONE_PX)
        run(SLIDE_MS)
        assertEquals("In its place", 0, drawnBelow())
    }

    @Test fun withoutMotionAPageIsInItsPlaceAtOnceAndItsTopIsNotRevealedApart() {
        motion.setEnabled(false)
        val top = Top(px(ROW_DP))
        motion.navigateCompose(page, top, FORWARD_DP)
        laidOut()
        assertEquals(0, drawnBelow())
        assertFalse(page.slide.moving)
        assertTrue(top.reveals.isEmpty())
    }

    @Test fun replacingTheScreenPutsASlidingPageInItsPlaceAtOnce() {
        motion.navigateCompose(page, Top(px(ROW_DP)), FORWARD_DP)
        laidOut()
        run(STEP_MS)
        motion.beforeReplace()
        assertEquals(0f, page.slide.offsetPx, 0f)
        laidOut()
        assertEquals(0, drawnBelow())
    }

    @Test fun theTopRowIsRevealedApartAsTheSlidingPageIsFirstDrawn() {
        val top = Top(px(ROW_DP))
        motion.navigateCompose(page, top, FORWARD_DP)
        assertTrue("Not before the page is drawn", top.reveals.isEmpty())
        laidOut()
        assertEquals(listOf(REVEAL_ALPHA to SLIDE_MS.toInt()), top.reveals)
    }

    @Test fun aPageShownWhereThePageBeforeWasHasItsTopRevealedFromItsFirstFrame() {
        // The page before is drawn; the next is shown in the same view, as the frame shows one page after another.
        val next = PageColumn(listOf(BlackRow(ROW_DP), BlankPart(PART_DP, PART)), Rect(), ScrollState(0))
        page.content = next
        motion.navigateCompose(page, next, FORWARD_DP)
        // On a device the view keeps its size, so the new page is laid out only as the view is drawn: the window's
        // frame tells that drawing starts before then, while how high the top row is is not yet known.
        page.viewTreeObserver.dispatchOnPreDraw()
        laidOut()
        val first = topOpacity()
        assertTrue("Drawn faint from its first frame: $first", first < FAINT)
    }

    @Test fun aSlidingPageIsNotDrawnOverTheTabsUnderIt() {
        // The page's view is the screen, with the tabs under the page, as the frame has it.
        page.tabs = BottomBar({ false }, {}, {}).apply { update(AuroraTheme.palette(activity), "portfolio", true) }
        (page.parent as ViewGroup).removeView(page)
        activity.setContentView(page)
        laidOut()
        val at = IntArray(2).also { page.getLocationOnScreen(it) }
        val place = UiNodes.tagged(page, PAGE_TAG).single()
        val tabs = UiNodes.tagged(page, BottomBar.TAG).single()
        // Moved down to the tabs, the page's black top row is half over them: drawn above them, not by their side.
        val half = px(ROW_DP) / 2
        page.slide.slide((tabs.top - half - place.top).toFloat(), SLIDE_MS.toInt(), LinearInterpolator())
        laidOut()
        fun picture() = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            .also { page.draw(Canvas(it)) }
        picture()
        val drawn = picture()
        val side = px(TABS_SIDE_DP) / 2
        assertEquals("The page is drawn in its place", Color.BLACK, drawn.getPixel(side, place.bottom - at[1] - 1))
        val beside = drawn.getPixel(side, tabs.top + half / 2 - at[1])
        assertTrue("Not by the tabs: ${Integer.toHexString(beside)}", beside != Color.BLACK)
    }

    @Test fun aTopTallerThanARowIsNotRevealedApart() {
        val top = Top(px(TALL_DP))
        motion.navigateCompose(page, top, FORWARD_DP)
        laidOut()
        assertTrue(top.reveals.isEmpty())
    }

    @Test fun aPagePutInItsPlaceBeforeItIsDrawnDoesNotRevealItsTop() {
        val top = Top(px(ROW_DP))
        motion.navigateCompose(page, top, FORWARD_DP)
        motion.beforeReplace()
        laidOut()
        assertTrue(top.reveals.isEmpty())
    }

    @Test fun aTopRowPutAtRestWhileItIsRevealedIsOpaqueAtOnce() {
        val column = page.content as PageColumn
        assertEquals(OPAQUE, topOpacity())
        column.reveal(Int.MAX_VALUE, { true }, REVEAL_ALPHA, SLIDE_MS.toInt(), LinearInterpolator())
        laidOut()
        run(STEP_MS)
        val revealing = topOpacity()
        assertTrue("Fading in: $revealing", revealing < OPAQUE)
        column.settle()
        laidOut()
        assertEquals(OPAQUE, topOpacity())
    }

    private companion object {
        const val FRAME_MS = 16L
        const val STEP_MS = 50L

        /** How long the slide takes, and a time about half way through it. */
        const val SLIDE_MS = 245L
        const val HALF_MS = 100L

        /** How far below its place a page coming on screen starts, and above it a page gone back to. */
        const val FORWARD_DP = 9
        const val BACK_DP = -7

        /** How opaque a revealed top row is drawn at first. */
        const val REVEAL_ALPHA = .76f

        /** A top row, and one taller than a row may be (72 dp) to be revealed apart. */
        const val ROW_DP = 56
        const val TALL_DP = 80

        const val ONE_PX = 1
        const val OPAQUE = 255

        /** Fainter than this, a top row is still being revealed: it starts at 194 (.76 of 255). */
        const val FAINT = 230
        val BLACK = androidx.compose.ui.graphics.Color.Black

        const val BAR_DP = 40

        /** The room at each side of the tabs. */
        const val TABS_SIDE_DP = 12
        const val PART_DP = 300
        const val PART = "slide.part"
        const val TOP = "slide.top"
    }
}
