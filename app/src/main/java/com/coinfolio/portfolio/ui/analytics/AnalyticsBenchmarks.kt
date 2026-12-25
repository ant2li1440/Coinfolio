package com.coinfolio.portfolio.ui.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.domain.Benchmarks
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.KitWholeWords
import kotlin.math.abs
import kotlin.math.max

/** One line of the comparison: whose result it is ([name]), the [result], and what it says beside the portfolio's. */
private class ComparedRow(val name: String, val result: Double, val beside: String?)

/**
 * «Сравнение с BTC и ETH»: the portfolio's result, and under it what the same money on the same days would have come
 * to in Bitcoin alone and in Ethereum alone (AnalyticsState.benchmarks), each with a bar from a common zero line and
 * with how much more or less than the portfolio it is. Nothing while the portfolio's result is not known or there is
 * no coin to compare it with (their prices have not come yet).
 */
@Composable
internal fun Compared(s: AnalyticsState, p: AuroraTheme.Palette) {
    val own = s.profit
    if (own == null || s.benchmarks.isEmpty()) return
    val rows = listOf(ComparedRow(appText(R.string.compared_portfolio), own, null)) + s.benchmarks.map {
        val name = appText(if (it.coin == Benchmarks.BITCOIN) R.string.compared_bitcoin else R.string.compared_ethereum)
        ComparedRow(name, it.result, beside(it.result, own))
    }
    val loss = max(0.0, -rows.minOf { it.result })
    val gain = max(0.0, rows.maxOf { it.result })
    val span = (loss + gain).takeIf { it > 0 } ?: 1.0
    Section(appText(R.string.compared_title), p)
    Text(appText(R.string.compared_note), style = VogueType.text(12.sp), color = Color(p.muted))
    Spacer(Modifier.height(6.dp))
    rows.forEach { row -> ComparedLine(row, (loss / span).toFloat(), (abs(row.result) / span).toFloat(), p) }
    if (s.benchmarks.any { it.estimated })
        Text(appText(R.string.compared_estimated), style = VogueType.text(12.sp), color = Color(p.muted),
            modifier = Modifier.padding(top = 6.dp))
}

/**
 * How [result] stands beside the portfolio's [own]: «на … больше портфеля» or «на … меньше портфеля», or nothing
 * when the two are written the same (a difference the page's amounts do not show is not said either).
 */
@Composable
private fun beside(result: Double, own: Double): String? = when {
    Formats.signedMoney(result) == Formats.signedMoney(own) -> null
    result > own -> appText(R.string.compared_more, Formats.money(result - own))
    else -> appText(R.string.compared_less, Formats.money(own - result))
}

/**
 * One result: its name and the amount on a line, under them its bar, [width] of the row wide from the zero line at
 * [zero] of the row (left of it for a loss), and what it says beside the portfolio's. Said as one thing.
 */
@Composable
private fun ComparedLine(row: ComparedRow, zero: Float, width: Float, p: AuroraTheme.Palette) {
    val amount = Formats.signedMoney(row.result)
    val said = listOfNotNull("${row.name}: $amount", row.beside).joinToString(", ")
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clearAndSetSemantics { contentDescription = said }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Half the row each: at the largest type the amount would leave the name a letter a line.
            Box(Modifier.weight(1f)) {
                KitWholeWords(row.name, VogueType.text(14.sp, FontWeight.SemiBold), p.text)
            }
            Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
                KitOneLine(amount, VogueType.text(15.sp, FontWeight.SemiBold), tone(row.result, false, p).toArgb(),
                    align = TextAlign.End)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp).height(10.dp)) {
            val full = maxWidth
            val bar = full * width
            Box(Modifier.offset(x = full * zero).width(1.dp).fillMaxHeight().background(Color(p.border)))
            Box(Modifier.offset(x = if (row.result < 0) full * zero - bar else full * zero).width(bar).fillMaxHeight()
                .clip(RoundedCornerShape(3.dp))
                .background(Color(if (row.result < 0) p.negative else p.positive).copy(alpha = .85f)))
        }
        if (row.beside != null)
            Text(row.beside, style = VogueType.text(12.sp), color = Color(p.muted),
                modifier = Modifier.padding(top = 4.dp))
    }
}
