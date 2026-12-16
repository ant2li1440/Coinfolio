package com.coinfolio.portfolio.ui.asset

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.ui.kit.KitCoinSign
import com.coinfolio.portfolio.ui.kit.KitCoinSignLook
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.kitViewSize
import kotlin.math.roundToInt

/**
 * What the row at the top of a coin's page shows, worked out by CoinPage: the coin's [name] (in small capitals),
 * its [ticker], [about] it (its rank by market cap and its price, or its price alone), its [sign], and the [origin]
 * of its price (its source and quote time; null when unknown).
 */
class CoinHeroLook @JvmOverloads constructor(
    val name: String,
    val ticker: String,
    val about: String,
    val sign: KitCoinSignLook,
    val origin: String? = null,
)

/** The tag of the row (Modifier.testTag), for tests to find it on the page. */
const val COIN_HERO_TAG = "coin.hero"

private const val TICKER_SP = 38
private const val ABOUT_SP = 15
private const val ORIGIN_SP = 12
private const val SIGN_DP = 64

/**
 * As the row of Views was: the name, the ticker and what is said about the coin one under another in the room left,
 * and the coin's sign at the end, all from the top. The ticker on one line, cut with «…» when it is too long. The
 * origin of the price, when known, under what is said about the coin, in small type.
 */
@Composable
internal fun Hero(look: CoinHeroLook, colors: KitColors, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().testTag(COIN_HERO_TAG), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            // The coin's page has no title in its heading row: its name is the heading TalkBack goes to.
            KitOverline(look.name, colors.muted, Modifier.semantics { heading() })
            Text(
                look.ticker,
                Modifier.clipToBounds().fillMaxWidth(),
                Color(colors.ink),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = viewType(TICKER_SP),
            )
            KitLabel(look.about, aboutType(), colors.muted)
            look.origin?.let { KitLabel(it, viewType(ORIGIN_SP), colors.muted) }
        }
        KitCoinSign(look.sign, SIGN_DP)
    }
}

/**
 * ViewKit's type for [sp] (kitType) at the size TextView gave it in pixels (kitViewSize): Compose would make large
 * type smaller than TextView did when the system's type is made larger, on Androids before 14.
 */
@Composable
private fun viewType(sp: Int): TextStyle {
    val type = kitType(sp.sp)
    return type.copy(fontSize = kitViewSize(type.fontSize.value.roundToInt()))
}

/**
 * What is said about the coin as its TextView had it: ViewKit's type for small text (tabular figures), with
 * Cormorant's italic face itself (VogueTheme.displayItalic) at 15sp.
 */
@Composable
private fun aboutType(): TextStyle {
    val context = LocalContext.current
    val family = remember(context) { FontFamily(VogueTheme.displayItalic(context)) }
    return viewType(ABOUT_SP).copy(fontFamily = family)
}
