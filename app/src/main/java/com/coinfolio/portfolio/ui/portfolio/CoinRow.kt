package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.graphics.Paint
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitSpaced

/**
 * What a coin row shows under its line: a [note] (null for none) in [noteColor], and a one-pixel divider in [divider]
 * (null for none: the last row has none).
 */
class CoinFooter(val note: String?, val noteColor: Int, val divider: Int?)

/** A coin row on the home page as PortfolioRows works it out: its [line] and what is under it ([footer]). */
class CoinRowLook(val line: CoinLineLook, val footer: CoinFooter)

/**
 * A coin row of the home page, drawn by Compose: its line, the note under it (as ViewKit.addNote added it) and the
 * divider. What the row does (its tap, ripple and press, and what a screen reader says of it) PortfolioRows sets on
 * the view [view] returns.
 */
object CoinRow {
    @JvmStatic
    fun view(context: Context, look: CoinRowLook): View = ComposeView(context).apply { setContent { Content(look) } }
}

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

/** The line, then the note and the divider, one under another, each as wide as the row. */
@Composable
private fun Content(look: CoinRowLook) {
    val footer = look.footer
    Column(Modifier.fillMaxWidth()) {
        CoinLine(look.line)
        footer.note?.let { KitSpaced(it, NOTE_SP.sp, footer.noteColor) }
        footer.divider?.let { Divider(it) }
    }
}
