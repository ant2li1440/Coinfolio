package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.util.TypedValue.COMPLEX_UNIT_SP
import android.util.TypedValue.applyDimension
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.ui.kit.kitFittedSize
import com.coinfolio.portfolio.ui.kit.kitType

/**
 * A coin row's value and result as PortfolioRows works them out: the [value] in [ink], and the [result] (the gain or
 * loss in money and percent) in [tone], as shown (muted while the amounts are hidden).
 */
class CoinValuesLook(val value: String, val result: String, val ink: Int, val tone: Int)

/**
 * The value and result at the end of a coin row on the home page, drawn by Compose: the column of amounts, as wide as
 * the row gives it. What the row does stays with its Views.
 */
object CoinValues {
    @JvmStatic
    fun view(context: Context, look: CoinValuesLook): View = ComposeView(context).apply { setContent { Values(look) } }
}

private const val VALUE_SP = 16
private const val VALUE_SMALLEST_SP = 9
private const val RESULT_SP = 11
private const val RESULT_SMALLEST_SP = 6

/** The value over the result, each at the right of the column, as the two TextViews were. */
@Composable
private fun Values(look: CoinValuesLook) {
    Column(Modifier.fillMaxWidth()) {
        Fitted(look.value, VALUE_SMALLEST_SP, VALUE_SP, look.ink)
        Fitted(look.result, RESULT_SMALLEST_SP, RESULT_SP, look.tone)
    }
}

/**
 * One amount as its TextView showed it: semi-bold, sized by auto-size from [largest] sp down to [smallest] to the
 * largest at which it is whole on one line, at the top right of the height its line has at [largest] (the TextView
 * kept the height it measured before shrinking its text); cut with an ellipsis when even [smallest] is too large.
 */
@Composable
private fun Fitted(amount: String, smallest: Int, largest: Int, color: Int) {
    val shown = I18n.tr(amount) ?: amount
    val metrics = LocalContext.current.resources.displayMetrics
    val density = LocalDensity.current
    // The size ViewKit.text set, in pixels as TextView works them out (TypedValue.applyDimension), not Compose's sp.
    val style = kitType(with(density) { applyDimension(COMPLEX_UNIT_SP, largest.toFloat(), metrics).toSp() }, true)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val size = kitFittedSize(shown, style, smallest, largest, Constraints(maxWidth = width))
        val full = remember(shown, style, width, measurer) {
            measurer.measure(shown, style, maxLines = 1, constraints = Constraints(maxWidth = width)).size.height
        }
        Box(Modifier.fillMaxWidth().height(with(density) { full.toDp() })) {
            Text(
                shown,
                Modifier.clipToBounds().fillMaxWidth(),
                Color(color),
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = style.copy(fontSize = size),
            )
        }
    }
}
