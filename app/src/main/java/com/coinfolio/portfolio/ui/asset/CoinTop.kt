package com.coinfolio.portfolio.ui.asset

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import com.coinfolio.portfolio.LivingArt
import com.coinfolio.portfolio.LivingArtPicture
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.kitPixels

/**
 * The top of a coin's page, worked out by CoinPage: the row with the coin's names and sign ([hero]), a short line
 * in [gold] under it, the value of the position ([value]), and the coin's artwork behind them ([art], none when
 * null) [artWidth] pixels wide.
 */
class CoinTopLook(
    val hero: CoinHeroLook,
    val gold: Int,
    val value: CoinValueLook,
    val art: LivingArt.Art?,
    val artWidth: Int,
)

/** The row, the gold line and the value at the top of a coin's page over its artwork, drawn by Compose as one view. */
object CoinTop {
    @JvmStatic
    fun view(context: Context, look: CoinTopLook, colors: KitColors): View =
        ComposeView(context).apply { setContent { Top(look, colors) } }
}

private const val ROW_TOP_DP = 6
private const val LINE_WIDTH_DP = 36
private const val LINE_DP = 2
private const val LINE_GAP_DP = 12

/**
 * As the block of Views was, one under another: the row 6dp down (Hero); the line, 36dp by 2dp at the start with
 * 12dp above and below; the value (Value). Behind them, as the frame of Views laid it, the artwork at the top of
 * the end, faded towards the text, exactly as high as they are: it never makes the top higher.
 */
@Composable
private fun Top(look: CoinTopLook, colors: KitColors) {
    Box(Modifier.fillMaxWidth()) {
        look.art?.let { art ->
            val width = with(LocalDensity.current) { look.artWidth.toDp() }
            Box(Modifier.matchParentSize()) {
                LivingArtPicture(art, true, Modifier.align(Alignment.TopEnd).width(width).fillMaxHeight())
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Hero(look.hero, colors, Modifier.padding(top = kitPixels(ROW_TOP_DP)))
            val line = Modifier
                .padding(vertical = kitPixels(LINE_GAP_DP))
                .size(kitPixels(LINE_WIDTH_DP), kitPixels(LINE_DP))
                .background(Color(look.gold))
            Box(line)
            Value(look.value, colors)
        }
    }
}
