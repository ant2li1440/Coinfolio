package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitFittedOverline
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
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
    fun view(context: Context, figures: List<HomeFigure>, colors: KitColors): View =
        ComposeView(context).apply { setContent { Figures(figures, colors) } }
}

private const val TOP_DP = 14
private const val RULE_DP = 34
private const val CELL_SIDES_DP = 4
private const val CELL_ENDS_DP = 10
private const val VALUE_TOP_DP = 4
private const val CAPTION_SMALLEST_SP = 7
private const val EDGE_QUARTERS = 3
private const val QUARTERS = 4

/** The rule above, the figures 14dp below it with short rules between them, and the rule below. */
@Composable
private fun Figures(figures: List<HomeFigure>, colors: KitColors) {
    Column(Modifier.fillMaxWidth()) {
        KitHairline(colors.line)
        val rule = with(LocalDensity.current) {
            Modifier
                .width(max(1, density.roundToInt() * EDGE_QUARTERS / QUARTERS).toDp())
                .height(kitPixels(RULE_DP))
                .background(Color(colors.line))
        }
        FigureRow(Modifier.padding(top = kitPixels(TOP_DP))) {
            figures.forEachIndexed { index, figure ->
                if (index > 0) Box(rule)
                Figure(figure, colors)
            }
        }
        KitHairline(colors.line)
    }
}

/** A figure: its label in small capitals over its value, both centred, 10dp above and below and 4dp aside. */
@Composable
private fun Figure(figure: HomeFigure, colors: KitColors) {
    Column(Modifier.padding(horizontal = kitPixels(CELL_SIDES_DP), vertical = kitPixels(CELL_ENDS_DP))) {
        // One line on narrow phones: the small capitals shrink instead of breaking a word.
        KitFittedOverline(figure.label, colors.muted, CAPTION_SMALLEST_SP, TextAlign.Center)
        KitLabel(
            figure.value,
            kitType(15.sp, bold = true),
            figure.tone,
            Modifier.padding(top = kitPixels(VALUE_TOP_DP)),
            TextAlign.Center,
        )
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
    var left = room.maxWidth - rules.sumOf { it.width }
    var count = (children.size + 1) / 2
    val figures = children.filterIndexed { index, _ -> index % 2 == 0 }.map { figure ->
        val share = left / count
        left -= share
        count--
        figure.measure(Constraints(share, share, 0, room.maxHeight))
    }
    val height = (figures + rules).maxOf { it.height }
    layout(room.maxWidth, height) {
        var x = 0
        figures.forEachIndexed { index, figure ->
            figure.place(x, 0)
            x += figure.width
            rules.getOrNull(index)?.let { rule ->
                rule.place(x, (height - rule.height) / 2)
                x += rule.width
            }
        }
    }
}
