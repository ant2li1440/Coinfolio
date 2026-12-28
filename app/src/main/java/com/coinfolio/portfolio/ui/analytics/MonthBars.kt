package com.coinfolio.portfolio.ui.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.domain.MonthProfit
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.LocalPinchZoom
import com.coinfolio.portfolio.ui.kit.PinchZoom
import kotlin.math.abs
import kotlin.math.max

private val BARS_HEIGHT = 120.dp
private val SMALLEST_BAR = 2.dp
private val WIDEST_BAR = 26.dp
private const val BAR_OF_ROOM = .66f

/** The least there is between the names of two months under their bars. */
private val BETWEEN_LABELS = 4.dp

/** The kind of chart the bars are to the page's pinch (PinchZoom): another than the history's. */
internal const val MONTH_BARS = "months"

/**
 * The bars of «Прибыль по месяцам»: over them which months of [all] they show ([window]: so many, as a span of time,
 * from which month to which) and what those months made together; under them, in a history long enough to show
 * other months, that two fingers do. On a page, two fingers spread or pinched over the bars leave fewer months or
 * more, around the month under them, and moved sideways slide the months (MonthsZoom); the page hears which to
 * [show]. A screen reader is offered the same as two actions.
 */
@Composable
internal fun MonthBars(
    all: List<MonthProfit>,
    window: MonthsWindow,
    names: MonthNames,
    p: AuroraTheme.Palette,
    show: (MonthsWindow) -> Unit,
) {
    val shown = window.within(all.size)
    val months = all.dropLast(shown.back).takeLast(shown.count)
    val span = monthsSpan(months, names)
    Total(span, months, p)
    Spacer(Modifier.height(10.dp))
    val now by rememberUpdatedState(Stretched(shown, all.size, show))
    val zoom = remember { MonthsZoom() }
    val wide = remember { FloatArray(1) }
    val target = remember {
        PinchZoom.Target(
            object : PinchZoom.Stretch {
                override fun stretch(apart: Float, from: Float, at: Float): Boolean {
                    val left = zoom.pinch(apart, from, at, now.shown, now.whole) ?: return false
                    now.show(left.window)
                    return left.tick
                }

                override fun rest() = zoom.rest()
            },
            MONTH_BARS,
        ) { if (wide[0] > 0f) it / wide[0] else 0f }
    }
    val pinch = LocalPinchZoom.current
    if (pinch != null) {
        DisposableEffect(pinch, target) {
            pinch.hold(target)
            onDispose { pinch.release(target) }
        }
    }
    val labels = listOf(appText(R.string.months_more_said) to true, appText(R.string.months_fewer_said) to false)
    val steps = labels.mapNotNull { (label, more) ->
        shown.stepped(all.size, more)?.let { next ->
            CustomAccessibilityAction(label) {
                show(next)
                true
            }
        }
    }
    val said = appText(R.string.months_bars_said, span)
    val place = Modifier.fillMaxWidth()
        .onGloballyPositioned {
            target.place = it.boundsInWindow()
            wide[0] = it.size.width.toFloat()
        }
        .clearAndSetSemantics {
            contentDescription = said
            customActions = steps
        }
    // Time runs from left to right in every language, as in the charts.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Bars(months, names, p, place) }
    if (all.size > MonthsWindow.LEAST)
        Text(appText(R.string.months_pinch_hint), style = VogueType.text(12.sp), color = Color(p.muted),
            modifier = Modifier.padding(top = 8.dp))
}

/** What the fingers stretch now: the months [shown] of a history of [whole], and who hears which to [show]. */
private class Stretched(val shown: MonthsWindow, val whole: Int, val show: (MonthsWindow) -> Unit)

/**
 * Which months the bars show, in words: how long they are together («7 месяцев», «1 год», «1,5 года», «4 года
 * 4 месяца»: from a year on in years, halves of a year as a number) and from which month to which («июл 2024 –
 * дек 2025»).
 */
@Composable
private fun monthsSpan(months: List<MonthProfit>, names: MonthNames): String {
    val context = LocalContext.current
    val count = months.size
    val years = count / MonthsWindow.YEAR
    val over = count % MonthsWindow.YEAR
    fun months(of: Int) = Texts.plural(context, R.plurals.months_span_months, of, of)
    val long = when {
        years == 0 -> months(count)
        over == 0 -> Texts.plural(context, R.plurals.months_span_years, years, years)
        over == MonthsWindow.HALF_YEAR ->
            appText(R.string.months_span_half_years, "$years${Formats.numbers.decimal}5")
        else -> Texts.plural(context, R.plurals.months_span_years, years, years) + " " + months(over)
    }
    fun named(month: MonthProfit) =
        Texts.get(context, R.string.month_and_year, names.short[month.month - 1], month.year)
    val first = named(months.first())
    val last = named(months.last())
    return if (count == 1) "$long · $first" else "$long · $first – $last"
}

/** Over the bars: which months they show ([span]) and, at the end of the line, what those [months] made together. */
@Composable
private fun Total(span: String, months: List<MonthProfit>, p: AuroraTheme.Palette) {
    val total = months.sumOf { it.profit }
    val amount = written(total, months.any { it.approximate })
    val said = appText(R.string.months_shown_total_said, amount)
    val type = VogueType.text(12.sp, FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        KitOneLine(span, type, p.text, Modifier.weight(1f))
        KitOneLine(amount, type, if (total == 0.0) p.muted else tone(total, false, p).toArgb(),
            Modifier.padding(start = 8.dp).clearAndSetSemantics { contentDescription = said })
    }
}

/**
 * A bar a month, the earliest first: up from the zero line for a month that added to the result, down from it for
 * one that took from it, the longest as long as the room. Under them the months' names (MonthLabels). Said as one
 * thing ([modifier]): the amounts are in the table.
 */
@Composable
private fun Bars(months: List<MonthProfit>, names: MonthNames, p: AuroraTheme.Palette, modifier: Modifier) {
    val loss = max(0.0, -months.minOf { it.profit })
    val gain = max(0.0, months.maxOf { it.profit })
    val span = (loss + gain).takeIf { it > 0 } ?: 1.0
    val zero = BARS_HEIGHT * (gain / span).toFloat()
    Box(modifier) {
        Box(Modifier.offset(y = zero).fillMaxWidth().height(1.dp).background(Color(p.border)))
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()) {
                months.forEach { month ->
                    Box(Modifier.weight(1f).height(BARS_HEIGHT), contentAlignment = Alignment.TopCenter) {
                        MonthBar(month.profit, zero, BARS_HEIGHT * (abs(month.profit) / span).toFloat(), p)
                    }
                }
            }
            MonthLabels(months, names, p)
        }
    }
}

/**
 * The months' names under their bars: under each bar up to a year of them, then under the first bar of each
 * quarter, half a year or year, so the names have room (MonthsWindow.labelStep), each from the left of its bar. The
 * year is under the first name and under every January.
 */
@Composable
private fun MonthLabels(months: List<MonthProfit>, names: MonthNames, p: AuroraTheme.Palette) {
    val step = MonthsWindow.labelStep(months.size)
    val label = VogueType.text(10.sp)
    val align = if (step == 1) TextAlign.Center else TextAlign.Start
    // Kept apart from the names beside it when the system's type is large: it shrinks to its room.
    val room = Modifier.fillMaxWidth().padding(horizontal = BETWEEN_LABELS / 2)
    Row(Modifier.fillMaxWidth()) {
        var at = 0
        var yearShown = false
        for (bars in MonthsWindow.labelRuns(months.map { it.month }, step)) {
            val month = months[at]
            at += bars
            Column(Modifier.weight(bars.toFloat())) {
                if (!MonthsWindow.labelled(month.month, step)) return@Column
                KitOneLine(names.short[month.month - 1], label, p.muted, room.padding(top = 4.dp), align)
                if (!yearShown || month.month == 1) KitOneLine(month.year.toString(), label, p.muted, room, align)
                yearShown = true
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
