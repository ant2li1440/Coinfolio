package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.graphics.Paint
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.DrawnRow
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitSpoken
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier

/**
 * What a coin row shows under its line: a [note] (null for none) in [noteColor], and a one-pixel divider in [divider]
 * (null for none: the last row has none).
 */
class CoinFooter(val note: String?, val noteColor: Int, val divider: Int?)

/** A coin row on the home page as PortfolioRows works it out: its [line] and what is under it ([footer]). */
class CoinRowLook(val line: CoinLineLook, val footer: CoinFooter)

/**
 * What a coin row does: a tap runs [open], and a screen reader hears [spoken], translated. Held, the row ripples in
 * [accent] and, while [motion] (the app's motion) is on, shrinks a little at once (AuroraMotion.press).
 */
class CoinRowTouch(val spoken: String, val accent: Int, val motion: BooleanSupplier, val open: Runnable)

/**
 * A coin row of the home page, drawn by Compose: its line, the note under it (as ViewKit.addNote added it) and the
 * divider, and what [touch] says it does. In the page's column it is a View of its own; in a long portfolio's list the
 * list draws it ([drawn]).
 */
object CoinRow {
    @JvmStatic
    fun view(context: Context, look: CoinRowLook, touch: CoinRowTouch): View =
        ComposeView(context).apply { setContent { RowContent(look, touch, null) } }

    /** The row of [coin] as a list draws it, coming on screen as [arrival] says (null: it is simply there). */
    @JvmStatic
    fun drawn(look: CoinRowLook, touch: CoinRowTouch, coin: String, arrival: CoinRowArrival?): DrawnRow =
        object : DrawnRow {
            override val key: Any = coin

            @Composable
            override fun Content() = RowContent(look, touch, arrival)
        }
}

/** The opacity of a row's ripple, as its RippleDrawable had it (the accent at 0x21). */
private const val RIPPLE_ALPHA = 0x21 / 255f

private const val NOTE_SP = 11

/** The divider under a coin row, as tests find it. */
const val COIN_DIVIDER_TAG = "coin-divider"

/**
 * A pixel-high line in [color], filled as a View's background colour (ColorDrawable) fills it: Compose's own fill
 * mixes a see-through colour with what is under it a shade differently.
 */
@Composable
private fun Divider(color: Int) {
    val paint = remember(color) { Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color } }
    val pixel = with(LocalDensity.current) { 1.toDp() }
    Box(
        Modifier.fillMaxWidth().height(pixel).testTag(COIN_DIVIDER_TAG).drawBehind {
            drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        },
    )
}

/**
 * The line, then the note and the divider, one under another, each as wide as the row. A screen reader hears the row
 * as one control, said by its description alone, as it heard the row's View.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowContent(look: CoinRowLook, touch: CoinRowTouch, arrival: CoinRowArrival?) {
    val footer = look.footer
    val interaction = remember { MutableInteractionSource() }
    var held by remember { mutableStateOf(false) }
    val scale = pressScale(touch.motion.asBoolean, held)
    val spoken = kitSpoken(touch.spoken)
    val alpha = RippleAlpha(RIPPLE_ALPHA, RIPPLE_ALPHA, RIPPLE_ALPHA, RIPPLE_ALPHA)
    val ripple = RippleConfiguration(Color(touch.accent), alpha)
    CompositionLocalProvider(LocalRippleConfiguration provides ripple) {
        Column(
            Modifier.fillMaxWidth()
                .arrival(arrival)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .pointerInput(Unit) {
                    // As AuroraMotion.press: held from the finger's touch, even before a scrolling page lets a tap
                    // begin, until it lifts, is taken by the page or leaves the row.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        held = true
                        waitForUpOrCancellation(PointerEventPass.Initial)
                        held = false
                    }
                }
                .clickable(interaction, ripple()) { touch.open.run() }
                .clearAndSetSemantics { contentDescription = spoken },
        ) {
            CoinLine(look.line)
            footer.note?.let { KitSpaced(it, NOTE_SP.sp, footer.noteColor) }
            footer.divider?.let { Divider(it) }
        }
    }
}
