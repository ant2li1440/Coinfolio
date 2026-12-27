package com.coinfolio.portfolio.ui.analytics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitOneLine
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

// ------------------------------------------------------------------ details

/**
 * What the page shows under the summary and the history: on the [tab] that is open (AnalyticsTabs) the blocks that
 * belong to it, and all of them when [tab] is null (the page composed ahead). The overview has none. A tab with
 * nothing to show yet says so, rather than be blank.
 */
@Composable
internal fun Details(s: AnalyticsState, p: AuroraTheme.Palette, m: AnalyticsViewModel, with: DetailsWith, tab: Int?) {
    if (tab == AnalyticsTabs.OVERVIEW) return
    val actions = with.actions
    val bars = with.bars
    Column(Modifier.fillMaxWidth()) {
        if (s.percentsHidden) {
            Text(appText(R.string.analytics_amounts_hidden), style = VogueType.text(14.sp),
                color = Color(p.muted), modifier = Modifier.padding(top = 24.dp))
            // No bars while the amounts are hidden: they grow again when shown.
            SideEffect { bars.keep(0) }
            return@Column
        }
        val all = tab == null
        if (tab != AnalyticsTabs.DYNAMICS && s.coins.isEmpty()) {
            Text(appText(R.string.analytics_tab_empty), style = VogueType.text(14.sp), color = Color(p.muted),
                modifier = Modifier.padding(top = 24.dp))
            return@Column
        }
        if (s.hidden && (all || tab == AnalyticsTabs.DYNAMICS)) {
            Text(appText(R.string.months_hidden), style = VogueType.text(12.sp), color = Color(p.muted),
                modifier = Modifier.padding(top = 24.dp))
        } else if (all || tab == AnalyticsTabs.DYNAMICS) {
            Months(s, p, MonthsWindow(m.monthsShown, m.monthsBack)) {
                m.monthsShown = it.count
                m.monthsBack = it.back
            }
        }
        if (all || tab == AnalyticsTabs.COMPOSITION) {
            Allocation(s, p, m, actions)
            HeldPlaces(s, p)
        }
        if (all || tab == AnalyticsTabs.COINS) {
            Contribution(s, p, m, bars)
            CoinTable(s, p, m, actions)
        }
        Spacer(Modifier.height(24.dp))
    }
}

private class Slice(val id: String, val label: String, val color: Color, val target: Float,
                    val coins: List<AnalyticsCoin>)

/** One donut, value or invested; every coin keeps its colour in both modes. */
@Composable
private fun Allocation(s: AnalyticsState, p: AuroraTheme.Palette, m: AnalyticsViewModel, actions: AnalyticsActions) {
    val byInvested = s.coins.filter { it.invested > 0 || (it.value ?: 0.0) > 0 }.sortedByDescending { it.invested }
    if (byInvested.isEmpty()) return
    val hues = if (p.dark) VogueTheme.DARK_SERIES else VogueTheme.LIGHT_SERIES
    val top = byInvested.take(hues.size)
    val rest = byInvested.drop(hues.size)
    val othersColor = Color(p.muted).copy(alpha = .45f)
    fun share(c: AnalyticsCoin) = ((if (m.investedMode) c.investedShare else c.share) ?: 0.0).toFloat()
    val others = appText(R.string.others_count, rest.size)
    val slices = top.mapIndexed { i, c -> Slice(c.id, c.symbol, Color(hues[i]), share(c), listOf(c)) } +
        (if (rest.isEmpty()) emptyList() else listOf(Slice("others", others,
            othersColor, rest.sumOf { share(it).toDouble() }.toFloat(), rest)))
    val total = if (m.investedMode) s.invested else s.value
    Section(appText(R.string.allocation), p)
    Segmented(listOf(appText(R.string.value), appText(R.string.put_in)), if (m.investedMode) 1 else 0, p) {
        m.investedMode = it == 1
        m.selectedSlice = null
    }
    Spacer(Modifier.height(16.dp))
    val animated = slices.map { slice ->
        key(slice.id) {
            animateFloatAsState(slice.target, tween(340, easing = FastOutSlowInEasing), label = "slice").value
        }
    }
    val sum = animated.sum().takeIf { it > 0f } ?: 1f
    val selected = slices.firstOrNull { it.id == m.selectedSlice }
    val donutSaid = appText(R.string.allocation_donut_said)
    Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.size(210.dp).pointerInput(slices.map { it.id }, animated) {
                detectTapGestures { tap ->
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = hypot(tap.x - c.x, tap.y - c.y)
                    if (r < size.width * .28f || r > size.width / 2f) {
                        m.selectedSlice = null
                        return@detectTapGestures
                    }
                    var angle =
                        Math.toDegrees(atan2((tap.y - c.y).toDouble(), (tap.x - c.x).toDouble())).toFloat() + 90f
                    if (angle < 0) angle += 360f
                    var start = 0f
                    for (i in slices.indices) {
                        val sweep = animated[i] / sum * 360f
                        if (angle >= start && angle < start + sweep) {
                            m.selectedSlice = if (m.selectedSlice == slices[i].id) null else slices[i].id
                            if (slices[i].id == "others") m.othersOpen = true
                            break
                        }
                        start += sweep
                    }
                }
            }.semantics {
                contentDescription = donutSaid
            },
        ) {
            val ring = size.minDimension * .13f
            val arc = Size(size.minDimension - ring, size.minDimension - ring)
            val origin = Offset(ring / 2f, ring / 2f)
            var start = -90f
            for (i in slices.indices) {
                val sweep = animated[i] / sum * 360f
                if (sweep <= 0.05f) continue
                val gap = if (slices.size > 1) .9f else 0f
                val emphasis = m.selectedSlice == null || m.selectedSlice == slices[i].id
                drawArc(slices[i].color.copy(alpha = if (emphasis) 1f else .35f), start + gap / 2,
                    max(0f, sweep - gap), false,
                    origin, arc, style = Stroke(width = if (m.selectedSlice == slices[i].id) ring * 1.18f else ring))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (selected == null) {
                Text(hide(s, total?.let { Formats.money(it) } ?: "—"),
                    style = VogueType.figure(24.sp, FontWeight.SemiBold), color = Color(p.text))
                Text(appText(if (m.investedMode) R.string.put_in else R.string.value).uppercase(Texts.locale()),
                    style = VogueType.overline(),
                    color = Color(p.muted))
            } else {
                val amount = selected.coins.sumOf { (if (m.investedMode) it.invested else it.value ?: 0.0) }
                val profit = selected.coins.mapNotNull { it.profit }.sum()
                Text(selected.label, style = VogueType.text(13.sp, FontWeight.SemiBold), color = Color(p.text))
                Text(hide(s, Formats.money(amount)), style = VogueType.figure(22.sp, FontWeight.SemiBold),
                    color = Color(p.text))
                Text(Formats.percent(selected.target.toDouble()) + " · " + hide(s, Formats.signedMoney(profit)),
                    style = VogueType.text(12.sp), color = tone(profit, false, p))
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    slices.forEach { slice ->
        val profit = slice.coins.mapNotNull { it.profit }.takeIf { it.isNotEmpty() }?.sum()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable {
                if (slice.id == "others") m.othersOpen = !m.othersOpen
                else m.selectedSlice = if (m.selectedSlice == slice.id) null else slice.id
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(slice.color))
            Text(slice.label, style = VogueType.text(14.sp, FontWeight.SemiBold), color = Color(p.text),
                modifier = Modifier.padding(start = 10.dp).weight(1f), maxLines = 1)
            Text(Formats.percent(slice.target.toDouble()), style = VogueType.text(13.sp), color = Color(p.muted))
            KitOneLine(hide(s, profit?.let { Formats.signedMoney(it) } ?: "—"),
                VogueType.text(13.sp, FontWeight.SemiBold), tone(profit, false, p).toArgb(), Modifier.width(96.dp),
                TextAlign.End)
        }
        if (slice.id == "others") AnimatedVisibility(m.othersOpen, enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 19.dp)) {
                slice.coins.forEach { c ->
                    Row(Modifier.fillMaxWidth().height(32.dp).clickable { actions.openCoin(c.id) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(c.symbol, style = VogueType.text(13.sp), color = Color(p.text),
                            modifier = Modifier.weight(1f))
                        Text(Formats.percent(share(c).toDouble()), style = VogueType.text(12.sp),
                            color = Color(p.muted))
                        KitOneLine(hide(s, c.profit?.let { Formats.signedMoney(it) } ?: "—"), VogueType.text(12.sp),
                            tone(c.profit, false, p).toArgb(), Modifier.width(96.dp), TextAlign.End)
                    }
                }
            }
        }
        Rule(p)
    }
}

/** Diverging bars: what each coin earned or lost, worst first. */
@Composable
private fun Contribution(s: AnalyticsState, p: AuroraTheme.Palette, m: AnalyticsViewModel, bars: Bars) {
    // With the amounts hidden the percents left are the only measure.
    val percent = m.contributionPercent || s.hidden
    fun amount(c: AnalyticsCoin): Double? = if (percent) c.profitPercent else c.profit
    val valued = AnalyticsViewModel.byContribution(s.coins, percent)
    if (valued.isEmpty()) {
        SideEffect { bars.keep(0) }
        return
    }
    // Compact by default (the biggest losers and winners), every coin after «Показать все».
    val shown = AnalyticsViewModel.shownContribution(valued, m.contributionOpen)
    // The bars drawn whole (every coin shown) or no longer shown are forgotten: they grow again when next shown.
    val growing = if (m.contributionOpen) 0 else shown.size
    SideEffect { bars.keep(growing) }
    val rest = valued - shown.toSet()
    val maxLoss = max(0.0, -(valued.minOf { amount(it)!! }))
    val maxGain = max(0.0, valued.maxOf { amount(it)!! })
    val span = (maxLoss + maxGain).takeIf { it > 0 } ?: 1.0
    val zero = (maxLoss / span).toFloat()
    Section(appText(R.string.contribution_to_result), p)
    Text(appText(R.string.contribution_note), style = VogueType.text(12.sp),
        color = Color(p.muted))
    Spacer(Modifier.height(8.dp))
    MoneyOrPercent(s, m, p)
    shown.forEachIndexed { index, coin ->
        val profit = amount(coin)!!
        val label = if (percent) Formats.signedPercent(profit) else Formats.signedMoney(profit)
        val target = (abs(profit) / span).toFloat()
        val width = if (m.contributionOpen) target else appear(target, index, bars.at(index))
        ContributionBar(coin, profit, label, BarPlace(zero, width), p)
    }
    if (valued.size > 6)
        Text(
            when {
                m.contributionOpen -> appText(R.string.collapse)
                rest.isNotEmpty() && !percent -> appText(R.string.show_all_and_rest, valued.size, rest.size,
                    Formats.signedMoney(rest.sumOf { it.profit!! }))
                else -> appText(R.string.show_all, valued.size)
            },
            style = VogueType.text(12.sp, FontWeight.SemiBold), color = Color(p.accent),
            modifier = Modifier.clickable { m.contributionOpen = !m.contributionOpen }
                .padding(top = 8.dp, bottom = 4.dp))
}

/** What «Вклад в результат» is measured in, to choose from: money or percents. No choice with the amounts hidden. */
@Composable
private fun MoneyOrPercent(s: AnalyticsState, m: AnalyticsViewModel, p: AuroraTheme.Palette) {
    if (s.hidden) return
    val units = listOf(appText(R.string.in_money), appText(R.string.in_percent))
    Segmented(units, if (m.contributionPercent) 1 else 0, p) { m.contributionPercent = it == 1 }
    Spacer(Modifier.height(10.dp))
}

/** Where a bar of «Вклад в результат» is: from the zero line at [zero] of the width, [width] of the width long. */
private class BarPlace(val zero: Float, val width: Float)

/** One coin's bar: what it earned ([profit], said as [label]) from the zero line ([place]), left of it for a loss. */
@Composable
private fun ContributionBar(
    coin: AnalyticsCoin,
    profit: Double,
    label: String,
    place: BarPlace,
    p: AuroraTheme.Palette,
) {
    val zero = place.zero
    Row(
        Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "${coin.name}: $label" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KitOneLine(coin.symbol, VogueType.text(13.sp, FontWeight.SemiBold), p.text, Modifier.width(58.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val full = maxWidth
            Box(Modifier.offset(x = full * zero).width(1.dp).fillMaxHeight().background(Color(p.border)))
            val bar = full * place.width
            val start = if (profit < 0) full * zero - bar else full * zero
            Box(Modifier.offset(x = start).align(Alignment.CenterStart).width(bar).height(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(if (profit < 0) p.negative else p.positive).copy(alpha = .85f)))
        }
        KitOneLine(label, VogueType.text(12.sp, FontWeight.SemiBold), tone(profit, false, p).toArgb(),
            Modifier.width(90.dp), TextAlign.End)
    }
}

/** Compact table with a sliding m.sort selector. */
@Composable
private fun CoinTable(s: AnalyticsState, p: AuroraTheme.Palette, m: AnalyticsViewModel, actions: AnalyticsActions) {
    val options = listOf(R.string.result, R.string.return_figure, R.string.value, R.string.put_in).map { appText(it) }
    Section(appText(R.string.coins), p)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            // Tapping the selected option again flips the order too.
            Segmented(options, m.sort, p) { if (it == m.sort) m.sortAscending = !m.sortAscending else m.sort = it }
        }
        val arrow = appText(if (m.sortAscending) R.string.ascending else R.string.descending)
        Box(Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(p.raised))
            .clickable { m.sortAscending = !m.sortAscending }.semantics { contentDescription = arrow },
            contentAlignment = Alignment.Center) {
            Text(if (m.sortAscending) "↑" else "↓", style = VogueType.text(18.sp, FontWeight.SemiBold),
                color = Color(p.accent))
        }
    }
    Spacer(Modifier.height(6.dp))
    run {
        val order = m.sort; val ascending = m.sortAscending
        val rows = AnalyticsViewModel.sorted(s.coins, order, ascending)
        Column { rows.forEach { c -> androidx.compose.runtime.key(c.id) { CoinRow(s, c, p, actions); Rule(p) } } }
    }
}

@Composable
private fun CoinRow(s: AnalyticsState, c: AnalyticsCoin, p: AuroraTheme.Palette, actions: AnalyticsActions) {
    val value = hide(s, c.value?.let { Formats.money(it) } ?: "—")
    val result = hide(s, c.profit?.let { Formats.signedMoney(it) } ?: "—") +
        (c.profitPercent?.let { " · " + Formats.signedPercent(it) } ?: "")
    val valueStyle = VogueType.text(15.sp, FontWeight.SemiBold)
    val resultStyle = VogueType.text(12.sp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        // With the system's type much larger, amounts beside the name would leave it a few letters a line: when they
        // take more than half the row, they go under it.
        val under = remember(value, result, constraints.maxWidth, measurer) {
            val widest = maxOf(measurer.measure(value, valueStyle, softWrap = false).size.width,
                measurer.measure(result, resultStyle, softWrap = false).size.width)
            widest > constraints.maxWidth / 2
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable { actions.openCoin(c.id) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo(c, p, actions)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(c.symbol, style = VogueType.text(15.sp, FontWeight.SemiBold), color = Color(p.text), maxLines = 1)
                // Two lines, so that with the system's type much larger the share is still read whole.
                Text(appText(R.string.name_and_share, c.name, c.share?.let { Formats.percent(it) } ?: "—"),
                    style = resultStyle, color = Color(p.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (under) {
                    Text(value, style = valueStyle, color = Color(p.text))
                    Text(result, style = resultStyle, color = tone(c.profit, false, p))
                }
            }
            if (!under) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(value, style = valueStyle, color = Color(p.text))
                    Text(result, style = resultStyle, color = tone(c.profit, false, p))
                }
            }
        }
    }
}

/** Coin logo drawn by Compose from the shared logo cache; the glyph until it arrives. */
@Composable
private fun Logo(c: AnalyticsCoin, p: AuroraTheme.Palette, actions: AnalyticsActions) {
    var bitmap by remember(c.id) { mutableStateOf(actions.cachedLogo(c.id)) }
    if (bitmap == null) LaunchedEffect(c.id) { actions.loadLogo(c.id) { bitmap = it } }
    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(p.raised)), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            androidx.compose.foundation.Image(remember(image) { image.asImageBitmap() }, null, Modifier.fillMaxSize())
        } else Text(c.glyph, style = VogueType.text(15.sp, FontWeight.SemiBold), color = Color(p.accent))
    }
}
