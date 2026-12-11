package com.coinfolio.portfolio

import android.os.Looper
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.coinfolio.portfolio.ui.kit.KitAmount
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The amount of a value (KitAmount) never shows another number than its own: too long for its room at 20sp, the
 * size its TextView stopped at, it grows smaller still; and too long even at its smallest, it ends in an ellipsis
 * instead of showing its first line as if it were the whole amount.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text measured as on a device
class KitAmountTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @Before fun russian() = AppLanguage.use(false)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** [amount] as laid out on screen in a room [width] dp wide and 60dp tall, as on a coin's page. */
    private fun laid(amount: String, width: Int): TextLayoutResult {
        val density = activity.resources.displayMetrics.density
        val view = ComposeView(activity).apply {
            setContent { KitAmount(amount, AMOUNT_SP, INK, Modifier.fillMaxSize(), Alignment.TopStart) }
        }
        val room = FrameLayout.LayoutParams((width * density).toInt(), (ROOM_DP * density).toInt())
        activity.setContentView(FrameLayout(activity).apply { addView(view, room) })
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        val drawn = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        val node = compose.onAllNodes(drawn, useUnmergedTree = true).fetchSemanticsNodes().single()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    /** Whether [laid] shows the whole of its text on its one line. */
    private fun whole(laid: TextLayoutResult) = laid.lineCount == 1 && !laid.isLineEllipsized(0) &&
        laid.getLineEnd(0) == laid.layoutInput.text.length

    @Test fun anAmountThatFitsIsWholeAtItsSize() {
        val laid = laid(USUAL, ROOM_WIDTH_DP)
        assertTrue("«$USUAL» is whole", whole(laid))
        assertTrue("at 20sp or more", laid.layoutInput.style.fontSize.value >= TEXT_VIEW_SMALLEST_SP)
    }

    @Test fun anAmountTooLongAtTwentySpGrowsSmallerToBeWhole() {
        val laid = laid(LONG, ROOM_WIDTH_DP)
        assertTrue("«$LONG» is whole", whole(laid))
        assertTrue("under 20sp", laid.layoutInput.style.fontSize.value < TEXT_VIEW_SMALLEST_SP)
    }

    @Test fun anAmountTooLongEvenAtItsSmallestEndsInAnEllipsis() {
        val laid = laid(ABSURD, ROOM_WIDTH_DP)
        assertEquals("one line", 1, laid.lineCount)
        assertTrue("«$ABSURD» ends in an ellipsis", laid.isLineEllipsized(0))
    }

    private companion object {
        const val AMOUNT_SP = 36
        const val INK = 0xFF000000.toInt()
        const val ROOM_WIDTH_DP = 150
        const val ROOM_DP = 60
        const val TEXT_VIEW_SMALLEST_SP = 20f

        /** A usual amount; one too long for 150dp at 20sp; and one too long for it at any size. */
        const val USUAL = "$42 000,00"
        const val LONG = "$1 026 000 000 000 000,00"
        const val ABSURD = "$1 000 000 000 000 000 000 000 000 000 000,00"
    }
}
