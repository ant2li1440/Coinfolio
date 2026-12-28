package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Space above and below a row of [KitSides] and beside its amounts (dp). */
private const val ROW_DP = 9
private const val GAP_DP = 12

/** A text of a row, in [style] and [color]. */
class KitLine(val text: String, val style: TextStyle, val color: Int)

/**
 * A row of a page: the [words] and beside them the [amounts], as wide as the widest of these, each line aligned to
 * the end. When that would leave the words so little room that one of them breaks (large type), the amounts go under
 * them.
 */
@Composable
fun KitSides(words: List<KitLine>, amounts: List<KitLine>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val gap = with(LocalDensity.current) { GAP_DP.dp.roundToPx() }
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = kitPixels(ROW_DP))) {
        val beside = constraints.maxWidth - gap - amounts.maxOf { measurer.measure(it.text, it.style).size.width }
        if (words.all { measurer.breaksBetweenWords(it.text, it.style, beside) }) {
            val across = if (words.size == 1) KitCenterVertically else Alignment.Top
            Row(Modifier.fillMaxWidth(), verticalAlignment = across) {
                Column(Modifier.weight(1f).padding(end = GAP_DP.dp)) { Lines(words) }
                Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.End) {
                    Lines(amounts, TextAlign.End)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Lines(words)
                Lines(amounts)
            }
        }
    }
}

@Composable
private fun Lines(lines: List<KitLine>, align: TextAlign? = null) {
    for (line in lines) KitLabel(line.text, line.style, line.color, align = align)
}
