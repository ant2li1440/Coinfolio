package com.coinfolio.portfolio

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.coinfolio.portfolio.ui.purchases.Ends
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A line of a purchase at large type: two texts at its ends, and when they do not fit, each shrunk alike to a
 * share of the line as wide as itself, with space kept between them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StackedLineTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val density = activity.resources.displayMetrics.density

    @After fun close() {
        controller.pause().stop().destroy()
    }

    /**
     * Where [left] and [right] are put by Ends in a line [width] dp wide, in the line. The line is that wide whatever
     * room the window gives it, and the places are read in the line, not clipped to the window: in a long run of
     * tests the window sometimes lays the line out with no room at all, and every place in it was then 0.
     */
    private fun ends(left: String, right: String, width: Int): Pair<Rect, Rect> {
        var start: Rect? = null
        var end: Rect? = null
        activity.setContent {
            Box(Modifier.requiredWidth(width.dp)) {
                Ends(
                    { Text(left, Modifier.onGloballyPositioned { start = it.inLine() }, softWrap = false) },
                    { Text(right, Modifier.onGloballyPositioned { end = it.inLine() }, softWrap = false) },
                )
            }
        }
        compose.waitForIdle()
        return checkNotNull(start) { "The left text was placed" } to checkNotNull(end) { "The right one was" }
    }

    /** Where this text is in the line that holds it. */
    private fun LayoutCoordinates.inLine() = Rect(positionInParent(), size.toSize())

    @Test fun twoThatFitStandAtTheEndsAtTheirOwnWidth() {
        val (alone, _) = ends(DATE, "", WIDE)
        val (start, end) = ends(DATE, PRICE, NARROW_ENOUGH)
        assertEquals("The left one at the start", 0f, start.left)
        assertEquals("At its own width", alone.width, start.width, 1f)
        assertEquals("The right one at the end", NARROW_ENOUGH * density, end.right, 1f)
    }

    @Test fun twoThatDoNotFitShareTheLineByTheirWidths() {
        val (date, _) = ends(DATE, "", WIDE)
        val (price, _) = ends(PRICE, "", WIDE)
        val (start, end) = ends(DATE, PRICE, TOO_NARROW)
        assertTrue("Narrower than its own width", start.width < date.width)
        assertEquals("Both shrunk alike", date.width / price.width, start.width / end.width, SHARE_SLACK)
        assertEquals("8dp kept between them", GAP * density, end.left - start.right, 1f)
        assertEquals("The right one at the end", TOO_NARROW * density, end.right, 1f)
    }

    private companion object {
        const val DATE = "01-04-2026"
        const val PRICE = "\$62 500,00 × 0,08"
        const val WIDE = 1000
        const val NARROW_ENOUGH = 300
        const val TOO_NARROW = 160
        const val GAP = 8
        const val SHARE_SLACK = 0.02f
    }
}
