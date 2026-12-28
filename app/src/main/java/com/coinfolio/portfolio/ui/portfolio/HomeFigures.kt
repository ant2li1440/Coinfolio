package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitFittedOverline
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitFittedSize
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import kotlin.math.max
import kotlin.math.roundToInt

/** One of the figures under the portfolio's value: its label, and its value with its colour as shown. */
class HomeFigure(val label: String, val value: String, val tone: Int)

/**
 * «Инвестировано», «Результат» and «Доходность» under the portfolio's value on the home page, between thin rules,
 * drawn by Compose. HomeSummary works out what they show.
 */
object HomeFigures {
    @JvmStatic
    fun part(figures: List<HomeFigure>, colors: KitColors): PagePart = object : PagePart {
        @Composable
        override fun Content() = Figures(figures, colors)
    }
}

private const val TOP_DP = 14
private const val RULE_DP = 34
private const val CELL_SIDES_DP = 4
private const val CELL_ENDS_DP = 10
private const val VALUE_TOP_DP = 4
private const val VALUE_SP = 15
private const val VALUE_SMALLEST_SP = 9
private const val CAPTION_SMALLEST_SP = 6
private const val EDGE_QUARTERS = 3
private const val QUARTERS = 4

private val VALUE = kitType(VALUE_SP.sp, bold = true)

/** The rule above, the figures 14dp below it with short rules between them, and the rule below. */
@Composable
private fun Figures(figures: List<HomeFigure>, colors: KitColors) {
    Column(Modifier.fillMaxWidth()) {
        KitHairline(colors.line)
        val density = LocalDensity.current
        val ruleWidth = max(1, density.density.roundToInt() * EDGE_QUARTERS / QUARTERS)
        val rule = Modifier
            .width(with(density) { ruleWidth.toDp() })
            .height(kitPixels(RULE_DP))
            .background(Color(colors.line))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val size = valueSize(figures, constraints.maxWidth - ruleWidth * (figures.size - 1))
            FigureRow(Modifier.padding(top = kitPixels(TOP_DP))) {
                figures.forEachIndexed { index, figure ->
                    if (index > 0) Box(rule)
                    Figure(figure, colors, size)
                }
            }
        }
        KitHairline(colors.line)
    }
}

/**
 * A figure: its label in small capitals over its value at [size], both centred, 10dp above and below and 4dp
 * aside.
 */
@Composable
private fun Figure(figure: HomeFigure, colors: KitColors, size: TextUnit) {
    Column(Modifier.padding(horizontal = kitPixels(CELL_SIDES_DP), vertical = kitPixels(CELL_ENDS_DP))) {
        // One line on narrow phones: the small capitals shrink instead of breaking a word.
        KitFittedOverline(figure.label, colors.muted, CAPTION_SMALLEST_SP, TextAlign.Center)
        KitLabel(
            figure.value,
            VALUE.copy(fontSize = size),
            figure.tone,
            Modifier.padding(top = kitPixels(VALUE_TOP_DP)),
            TextAlign.Center,
        )
    }
}

/**
 * The one size of the three amounts: the largest, 15sp at most, at which each is whole on one line in its figure
 * (the figures share [room] pixels as FigureRow shares them, less their sides); 9sp when one is longer still, and
 * then it breaks as before rather than lose a digit. A figure narrower than its sides (a page with no room yet, for
 * a moment while it is laid out) gives its amount no room, not less than none.
 */
@Composable
private fun valueSize(figures: List<HomeFigure>, room: Int): TextUnit {
    val sides = with(LocalDensity.current) { kitPixels(CELL_SIDES_DP).roundToPx() } * 2
    val sizes = figures.zip(shares(room, figures.size)) { figure, share ->
        kitFittedSize(figure.value, VALUE, VALUE_SMALLEST_SP, VALUE_SP, Constraints(maxWidth = max(0, share - sides)))
    }
    return sizes.minByOrNull { it.value } ?: VALUE.fontSize
}

/**
 * [room] pixels shared by [count] equal weights as LinearLayout shares them: each in turn its part rounded down.
 * Less room than none (rules wider than a page with no room yet) is none: each part is 0.
 */
private fun shares(room: Int, count: Int): List<Int> {
    var left = max(0, room)
    return List(count) { index ->
        (left / (count - index)).also { left -= it }
    }
}

/**
 * The figures and the rules between them side by side, as the horizontal LinearLayout placed them: each rule as
 * wide as itself and centred in the row's height; the figures share what is left by equal weights, each in turn
 * taking its part rounded down (the last gets the odd pixels), at the top of the row.
 */
@Composable
private fun FigureRow(modifier: Modifier, content: @Composable () -> Unit) = Layout(
    content,
    modifier.fillMaxWidth(),
) { children, room ->
    // Rules sit between figures: every second child.
    val rules = children.filterIndexed { index, _ -> index % 2 == 1 }.map { it.measure(Constraints()) }
    val cells = children.filterIndexed { index, _ -> index % 2 == 0 }
    val figures = cells.zip(shares(room.maxWidth - rules.sumOf { it.width }, cells.size)) { figure, share ->
        figure.measure(Constraints(share, share, 0, room.maxHeight))
    }
    val height = (figures + rules).maxOf { it.height }
    layout(room.maxWidth, height) {
        var x = 0
        figures.forEachIndexed { index, figure ->
            figure.placeRelative(x, 0)
            x += figure.width
            rules.getOrNull(index)?.let { rule ->
                rule.placeRelative(x, (height - rule.height) / 2)
                x += rule.width
            }
        }
    }
}
