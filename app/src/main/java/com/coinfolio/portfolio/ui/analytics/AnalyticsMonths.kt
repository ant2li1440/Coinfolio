package com.coinfolio.portfolio.ui.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitOneLine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The most months the bars show: the last year. */
private const val BARS = 12

/** The most years the table shows side by side; with more it is moved sideways, the latest shown first. */
private const val YEARS_ACROSS = 3
private const val MONTHS_IN_YEAR = 12
private val BARS_HEIGHT = 120.dp
private val SMALLEST_BAR = 2.dp
private val WIDEST_BAR = 26.dp
private val MONTH_COLUMN = 44.dp

/** The names of the months in the language the app shows: [short] under a bar and in the table, [full] when said. */
private class MonthNames(val short: List<String>, val full: List<String>)

/** [month]'s amount as the page writes it: signed, and after «≈» when it is approximate. */
private fun written(profit: Double, approximate: Boolean): String =
    (if (approximate) "≈\u00A0" else "") + Formats.signedMoney(profit)

/**
 * «Прибыль по месяцам»: what each calendar month added to the portfolio's result or took from it
 * (AnalyticsState.months): bars for the last twelve months from a common zero line, and under them a table of every
 * month by year with each year's total. Nothing while the result is not known or the history is not counted yet.
 */
@Composable
internal fun Months(s: AnalyticsState, p: AuroraTheme.Palette) {
    if (s.months.isEmpty()) return
    val names = MonthNames(appText(R.string.months_short).split('|'), appText(R.string.months_full).split('|'))
    Section(appText(R.string.months_title), p)
    Text(appText(R.string.months_note), style = VogueType.text(12.sp), color = Color(p.muted))
    Spacer(Modifier.height(12.dp))
    MonthBars(s.months.takeLast(BARS), names, p)
    Spacer(Modifier.height(14.dp))
    MonthTable(s.months, names, p)
    val notes = listOfNotNull(
        R.string.months_earlier.takeIf { s.months.first().year + YEARS_ACROSS <= s.months.last().year },
        R.string.months_approximate.takeIf { s.months.any { it.approximate } },
    )
    val note = VogueType.text(12.sp)
    notes.forEach { Text(appText(it), style = note, color = Color(p.muted), modifier = Modifier.padding(top = 8.dp)) }
}

/**
 * A bar a month, the earliest first: up from the zero line for a month that added to the result, down from it for
 * one that took from it, the longest as long as the room. Under each its month, and the year under the first and
 * under every January. Said as one thing: the amounts are in the table.
 */
@Composable
private fun MonthBars(months: List<MonthProfit>, names: MonthNames, p: AuroraTheme.Palette) {
    val loss = max(0.0, -months.minOf { it.profit })
    val gain = max(0.0, months.maxOf { it.profit })
    val span = (loss + gain).takeIf { it > 0 } ?: 1.0
    val zero = BARS_HEIGHT * (gain / span).toFloat()
    val said = appText(R.string.months_bars_said)
    Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = said }) {
        Box(Modifier.offset(y = zero).fillMaxWidth().height(1.dp).background(Color(p.border)))
        Row(Modifier.fillMaxWidth()) {
            months.forEachIndexed { index, month ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(BARS_HEIGHT), contentAlignment = Alignment.TopCenter) {
                        MonthBar(month.profit, zero, BARS_HEIGHT * (abs(month.profit) / span).toFloat(), p)
                    }
                    val label = VogueType.text(10.sp)
                    // Kept apart from the months beside it when the system's type is large: it shrinks to its room.
                    val room = Modifier.fillMaxWidth().padding(horizontal = BETWEEN_LABELS / 2)
                    KitOneLine(names.short[month.month - 1], label, p.muted, room.padding(top = 4.dp), TextAlign.Center)
                    if (index == 0 || month.month == 1)
                        KitOneLine(month.year.toString(), label, p.muted, room, TextAlign.Center)
                }
            }
        }
    }
}

/** One month's bar, [length] long from the zero line [zero] under the top; none for a month that changed nothing. */
@Composable
private fun MonthBar(profit: Double, zero: Dp, length: Dp, p: AuroraTheme.Palette) {
    if (profit == 0.0) return
    // A month too small to see beside the largest is still a bar.
    val bar = if (length < SMALLEST_BAR) SMALLEST_BAR else length
    Box(Modifier.offset(y = if (profit < 0) zero else zero - bar).widthIn(max = WIDEST_BAR).fillMaxWidth(BAR_OF_ROOM)
        .height(bar).clip(RoundedCornerShape(3.dp))
        .background(Color(if (profit < 0) p.negative else p.positive).copy(alpha = .85f)))
}

private const val BAR_OF_ROOM = .66f

/** The least there is between the names of two months under their bars. */
private val BETWEEN_LABELS = 4.dp

/**
 * Every month by year: a line for each month of the calendar that the history has in some year, a column a year, the
 * earliest year first, and under them each year's total. Up to three years share the width; with more the years are
 * moved sideways under a finger, the latest shown first, and the months' names stay. A month a year has not is left
 * empty.
 */
@Composable
private fun MonthTable(months: List<MonthProfit>, names: MonthNames, p: AuroraTheme.Palette) {
    val years = months.map { it.year }.distinct()
    val lines = (1..MONTHS_IN_YEAR).filter { number -> months.any { it.month == number } }
    val measures = TableMeasures(with(LocalDensity.current) { LINE_SP.sp.toDp() }, lines)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val column = (maxWidth - MONTH_COLUMN) / min(years.size, YEARS_ACROSS)
        Row {
            Column(Modifier.width(MONTH_COLUMN)) {
                Cell(measures.line, p) {}
                lines.forEach { Cell(measures.line, p) { Label(names.short[it - 1], p.muted, TextAlign.Start) } }
                Cell(measures.line, p) { Label(appText(R.string.months_total), p.text, TextAlign.Start) }
            }
            // From its end: the latest years are the ones first seen.
            Row(Modifier.horizontalScroll(rememberScrollState(Int.MAX_VALUE))) {
                years.forEach { year ->
                    Column(Modifier.width(column)) { Year(year, months.filter { it.year == year }, names, measures, p) }
                }
            }
        }
    }
}

/** What the columns of the table share: how high a line is, and the months of the calendar the lines are of. */
private class TableMeasures(val line: Dp, val lines: List<Int>)

/** The height of a line of the table, in the type's own measure: it grows with the system's type. */
private const val LINE_SP = 30

/** A year of the table: its number, its months' amounts (each said with its month) and their total. */
@Composable
private fun Year(
    year: Int,
    months: List<MonthProfit>,
    names: MonthNames,
    measures: TableMeasures,
    p: AuroraTheme.Palette,
) {
    Cell(measures.line, p) { Label(year.toString(), p.muted, TextAlign.End) }
    for (number in measures.lines) {
        val month = months.firstOrNull { it.month == number }
        Cell(measures.line, p) {
            if (month != null) Amount(written(month.profit, month.approximate), month.profit, p,
                "${names.full[number - 1]} $year")
        }
    }
    Cell(measures.line, p) {
        val total = months.sumOf { it.profit }
        Amount(written(total, months.any { it.approximate }), total, p, appText(R.string.months_total_of, year))
    }
}

/** A cell of the table, [line] high, with a rule under it. */
@Composable
private fun Cell(line: Dp, p: AuroraTheme.Palette, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(line), contentAlignment = Alignment.CenterStart) { content() }
    Rule(p)
}

/** A month's or a year's name in the table. */
@Composable
private fun Label(name: String, color: Int, align: TextAlign) =
    KitOneLine(name, VogueType.text(12.sp, FontWeight.SemiBold), color, Modifier.fillMaxWidth(), align)

/**
 * An amount of the table, in the colour of a gain or a loss (of neither for nothing), said with what it is of ([of]:
 * «Январь 2025»).
 */
@Composable
private fun Amount(written: String, profit: Double, p: AuroraTheme.Palette, of: String) =
    KitOneLine(written, VogueType.text(12.sp, FontWeight.SemiBold),
        if (profit == 0.0) p.muted else tone(profit, false, p).toArgb(),
        Modifier.fillMaxWidth().padding(start = 6.dp).clearAndSetSemantics { contentDescription = "$of: $written" },
        TextAlign.End)
