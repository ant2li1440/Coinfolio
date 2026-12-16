package com.coinfolio.portfolio

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.coinfolio.portfolio.ui.analytics.Segmented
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

/** The coins' sort switch on «Аналитика»: four options in one row, two to a row with the system's type at 200%. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SegmentedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @After fun close() {
        controller.pause().stop().destroy()
    }

    /** Where each option is: its left and top in the window. */
    private fun places(): List<Pair<Float, Float>> {
        val palette = AuroraTheme.palette(activity)
        activity.setContent { Segmented(OPTIONS, 0, palette) {} }
        compose.waitForIdle()
        return OPTIONS.map {
            val bounds = compose.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot
            bounds.left to bounds.top
        }
    }

    @Test fun oneRowAtNormalType() {
        val places = places()
        assertEquals("All in one row", 1, places.map { it.second }.distinct().size)
        assertEquals("Side by side", places.sortedBy { it.first }, places)
    }

    @Config(fontScale = 2f)
    @Test
    fun twoToARowAtTheLargestType() {
        val (lefts, tops) = places().unzip()
        assertEquals("The first two in one row", tops[0], tops[1])
        assertEquals("The last two in one row", tops[2], tops[3])
        assertTrue("The last two under the first two", tops[2] > tops[0])
        assertEquals("In two columns", lefts.take(2), lefts.drop(2))
    }

    private companion object {
        val OPTIONS = listOf("Результат", "Доходность", "Стоимость", "Вложено")
    }
}
