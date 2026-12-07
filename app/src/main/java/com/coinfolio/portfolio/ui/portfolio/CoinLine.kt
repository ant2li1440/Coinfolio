package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.util.TypedValue.COMPLEX_UNIT_SP
import android.util.TypedValue.applyDimension
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.domain.BalanceHistory
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.kitFittedSize
import com.coinfolio.portfolio.ui.kit.kitSpoken
import com.coinfolio.portfolio.ui.kit.kitType

/** The coin's [ticker] and [name], and its [quote] (the price of one coin) with what a screen reader says of it. */
class CoinNames(val ticker: String, val name: String, val quote: String, val quoteSaid: String)

/**
 * The coin's [value] and [result] (the gain or loss in money and percent), and the colours of the text ([ink]), of
 * the secondary text ([muted]) and of the result ([tone], muted while the amounts are hidden).
 */
class CoinAmounts(val value: String, val result: String, val ink: Int, val muted: Int, val tone: Int)

/**
 * A coin row's line after the coin's sign, as PortfolioRows works it out: its [names] and [amounts]; the days of its
 * [sparkline], or null for none; whether the system's type is large ([largeType]: the price goes under the name, and
 * the amounts take three fifths of the line); and otherwise the amounts' width ([valuesWidth], in dp).
 */
class CoinLineLook(
    val names: CoinNames,
    val amounts: CoinAmounts,
    val sparkline: List<BalanceHistory.Record>?,
    val largeType: Boolean,
    val valuesWidth: Int,
)

/**
 * The line of a coin row on the home page after the coin's sign, drawn by Compose: the ticker over the name, the
 * sparkline, the price, and the value over the result. What the row does stays with its Views.
 */
object CoinLine {
    @JvmStatic
    fun view(context: Context, look: CoinLineLook): View = ComposeView(context).apply { setContent { Line(look) } }
}

private const val TICKER_SP = 15
private const val NAME_SP = 11
private const val QUOTE_SP = 11
private const val QUOTE_SMALLEST_SP = 6
private const val VALUE_SP = 16
private const val VALUE_SMALLEST_SP = 9
private const val RESULT_SP = 11
private const val RESULT_SMALLEST_SP = 6

/** From the smallest sp to the largest, the sizes an amount's auto-size had. */
private val QUOTE_SIZES = QUOTE_SMALLEST_SP..QUOTE_SP
private val VALUE_SIZES = VALUE_SMALLEST_SP..VALUE_SP
private val RESULT_SIZES = RESULT_SMALLEST_SP..RESULT_SP

/** With large type, the amounts' weight against the ticker and name's 1: three fifths of the line. */
private const val VALUES_SHARE = 1.5f

private val SPARKLINE_WIDTH = 42.dp
private val SPARKLINE_HEIGHT = 24.dp

/**
 * The parts side by side, each centred in the line's height as the row's LinearLayout centred its Views: the ticker
 * and name take what the others leave, or, with large type, two fifths of the line (LinearLayout's weights: its share
 * cut to whole pixels, the amounts the rest). The row's LinearLayout first measures the line with no bound on its
 * width (to align baselines) and then with its share; in that first pass the parts take what they need.
 */
@Composable
private fun Line(look: CoinLineLook) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val bounded = constraints.hasBoundedWidth
        Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
            if (look.largeType && !bounded) {
                Identity(look, Modifier)
                Values(look, Modifier)
            } else if (look.largeType) {
                val identity = (width / (1 + VALUES_SHARE)).toInt()
                Identity(look, Modifier.width(with(density) { identity.toDp() }))
                Values(look, Modifier.width(with(density) { (width - identity).toDp() }))
            } else {
                Identity(look, Modifier.weight(1f))
                look.sparkline?.let { days ->
                    val palette = AuroraTheme.palette(LocalContext.current)
                    Sparkline(days, palette, Modifier.size(SPARKLINE_WIDTH, SPARKLINE_HEIGHT))
                }
                Quote(look, Modifier.padding(start = 2.dp, end = 3.dp))
                Values(look, Modifier.width(look.valuesWidth.dp))
            }
        }
    }
}

/** The ticker over the name, each on one line cut with an ellipsis; with large type, the price under them. */
@Composable
private fun Identity(look: CoinLineLook, modifier: Modifier) {
    val names = look.names
    val muted = look.amounts.muted
    Column(modifier.padding(start = 8.dp, end = 4.dp)) {
        OneLine(names.ticker, TICKER_SP, look.amounts.ink, bold = true)
        OneLine(names.name, NAME_SP, muted)
        if (look.largeType) {
            Box(Modifier.fillMaxWidth().semantics { contentDescription = kitSpoken(names.quoteSaid) }) {
                Fitted(names.quote, QUOTE_SIZES, muted, bold = false, TextAlign.Start)
            }
        }
    }
}

/** The price of one coin, as wide as its text. */
@Composable
private fun Quote(look: CoinLineLook, modifier: Modifier) {
    val names = look.names
    val shown = I18n.tr(names.quote) ?: names.quote
    val said = Modifier.semantics { contentDescription = kitSpoken(names.quoteSaid) }
    Text(shown, modifier.then(said), Color(look.amounts.muted), style = kitType(viewSize(QUOTE_SP)))
}

/** The value over the result, each at the right of the column. */
@Composable
private fun Values(look: CoinLineLook, modifier: Modifier) {
    val amounts = look.amounts
    Column(modifier) {
        Fitted(amounts.value, VALUE_SIZES, amounts.ink, bold = true, TextAlign.End)
        Fitted(amounts.result, RESULT_SIZES, amounts.tone, bold = true, TextAlign.End)
    }
}

/** ViewKit.text's [sp], in pixels as TextView works them out (TypedValue.applyDimension), as Compose's size. */
@Composable
private fun viewSize(sp: Int): TextUnit {
    val metrics = LocalContext.current.resources.displayMetrics
    return with(LocalDensity.current) { applyDimension(COMPLEX_UNIT_SP, sp.toFloat(), metrics).toSp() }
}

/** A single-line TextView's text: as wide as its column, cut with an ellipsis at its end when too long. */
@Composable
private fun OneLine(text: String, sp: Int, color: Int, bold: Boolean = false) {
    val shown = I18n.tr(text) ?: text
    Text(
        shown,
        Modifier.clipToBounds().fillMaxWidth(),
        Color(color),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        style = kitType(viewSize(sp), bold),
    )
}

/**
 * An amount as its auto-sized TextView showed it: of its [sizes] (in sp), the largest at which it is whole on one
 * line, placed by [align] at the top of the height its line has at the largest size (the TextView kept the height it
 * measured before shrinking its text); cut with an ellipsis when even the smallest is too large.
 */
@Composable
private fun Fitted(amount: String, sizes: IntRange, color: Int, bold: Boolean, align: TextAlign) {
    val shown = I18n.tr(amount) ?: amount
    val density = LocalDensity.current
    val style = kitType(viewSize(sizes.last), bold)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val size = kitFittedSize(shown, style, sizes.first, sizes.last, Constraints(maxWidth = width))
        val full = remember(shown, style, width, measurer) {
            measurer.measure(shown, style, maxLines = 1, constraints = Constraints(maxWidth = width)).size.height
        }
        Box(Modifier.fillMaxWidth().height(with(density) { full.toDp() })) {
            Text(
                shown,
                Modifier.clipToBounds().fillMaxWidth(),
                Color(color),
                textAlign = align,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = style.copy(fontSize = size),
            )
        }
    }
}
