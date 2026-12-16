package com.coinfolio.portfolio

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.kitLineScaled
import com.coinfolio.portfolio.ui.kit.kitLineSpaced
import com.coinfolio.portfolio.ui.kit.kitType
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * How far apart the lines of a text with extra space between them are (insights paragraphs, the facts over the
 * history chart): a line's own height and the extra, at normal type and with the system's type at its largest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KitLinesTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @After fun close() {
        controller.pause().stop().destroy()
    }

    /** From one line's top to the next one's, and a line's natural height, both in pixels. */
    private fun apart(spaced: Boolean): Pair<Float, Int> {
        var layout: TextLayoutResult? = null
        var natural = 0
        activity.setContent {
            val plain = kitType(SIZE.sp)
            natural = rememberTextMeasurer().measure("Ag", plain).size.height
            val style = if (spaced) kitLineSpaced(plain, EXTRA.dp) else kitLineScaled(plain, MULTIPLIER)
            Text(TEXT, Modifier.width(WIDTH.dp), style = style, onTextLayout = { layout = it })
        }
        shadowOf(Looper.getMainLooper()).idle()
        val result = checkNotNull(layout) { "The text was laid out" }
        assertTrue("The text takes several lines, not ${result.lineCount} in ${result.size}", result.lineCount > 2)
        return result.getLineTop(1) - result.getLineTop(0) to natural
    }

    private fun spacedLinesAreTheirHeightAndTheExtraApart() {
        val (pitch, natural) = apart(spaced = true)
        val extra = (EXTRA * activity.resources.displayMetrics.density).roundToInt()
        assertEquals("Lines are their height and ${EXTRA}dp apart", (natural + extra).toFloat(), pitch, HALF)
    }

    private fun scaledLinesAreTheirHeightTimesTheMultiplierApart() {
        val (pitch, natural) = apart(spaced = false)
        val expected = natural + (natural * (MULTIPLIER - 1) + HALF).toInt()
        assertEquals("Lines are their height times $MULTIPLIER apart", expected.toFloat(), pitch, HALF)
    }

    @Test fun spacedAtNormalType() = spacedLinesAreTheirHeightAndTheExtraApart()

    @Config(fontScale = 2f)
    @Test
    fun spacedAtTheLargestType() = spacedLinesAreTheirHeightAndTheExtraApart()

    @Test fun scaledAtNormalType() = scaledLinesAreTheirHeightTimesTheMultiplierApart()

    @Config(fontScale = 2f)
    @Test
    fun scaledAtTheLargestType() = scaledLinesAreTheirHeightTimesTheMultiplierApart()

    private companion object {
        const val SIZE = 14
        const val EXTRA = 3
        const val MULTIPLIER = 1.15f
        const val WIDTH = 200
        const val HALF = 0.5f
        const val TEXT = "Крупнейшая позиция — BTC (54%), три крупнейшие — 91%. Одна монета определяет большую часть."
    }
}
