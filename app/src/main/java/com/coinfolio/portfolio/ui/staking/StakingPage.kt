package com.coinfolio.portfolio.ui.staking

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.exchanges.StateHead
import com.coinfolio.portfolio.ui.kit.KitBrand
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.breaksBetweenWords
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitRowTap
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/*
 * «Стейкинг» and «История наград», drawn by Compose: the coins of the portfolio that earn and what they brought,
 * exchange by exchange. It only draws: StakingScreen and RewardsScreen work out what is shown.
 */

/** Space above the total, above the block of an exchange, above and below a row and beside its amounts (dp). */
private const val TOTAL_DP = 6
private const val BLOCK_DP = 18
private const val ROW_DP = 9
private const val GAP_DP = 12

/** A figure under the total: what it is ([label]) and how much ([value]). */
class StakeFigure(val label: String, val value: String)

/**
 * A position: its coin ([asset]), what is told of it ([lines]), its [value] and [quantity]. A screen reader hears it as
 * one, by [spoken]. A tap runs [open] (the coin's page); with none, the row is not for tapping. Among the rewards the
 * row is a day in place of a coin, and has no quantity.
 */
class StakeRow(
    val asset: String,
    val lines: List<String>,
    val value: String,
    val quantity: String?,
    val spoken: String,
    val open: Runnable?,
)

/**
 * The positions on one exchange: its [title] after its sign, their [total], what could not be read ([note]) and the
 * [rows]. A tap on the title opens the exchange's page. The positions the user has written down are a group without a
 * sign and a page.
 */
class StakeGroup(
    val title: String,
    val brand: KitBrand?,
    val total: String,
    val note: String?,
    val rows: List<StakeRow>,
    val open: Runnable?,
)

/**
 * The page: the [total] of the positions (null when there are none), a [note] under it, the [figures], the [groups],
 * the buttons that write a position down and, when no exchange is connected, connect one ([actions]) and the [footer].
 */
class StakingView(
    val total: String?,
    val note: String,
    val figures: List<StakeFigure>,
    val groups: List<StakeGroup>,
    val actions: List<PageAction>,
    val footer: String?,
)

/** «Стейкинг» under its heading, as a part of the page. */
fun stakingPart(view: StakingView, look: WalletsLook): PagePart = object : PagePart {
    @Composable
    override fun Content() = Page(view, look)
}

@Composable
private fun Page(view: StakingView, look: WalletsLook) {
    val c = look.text
    Column(Modifier.fillMaxWidth()) {
        view.total?.let { KitLabel(it, kitType(30.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
        KitSpaced(view.note, if (view.total == null) 13.sp else 12.sp, c.muted)
        for (figure in view.figures) Figure(figure, look)
        for (group in view.groups) Group(group, look)
        for (action in view.actions) KitPageAction(action, look.motion, Modifier.padding(top = kitPixels(ROW_DP)))
        view.footer?.let { KitSpaced(it, 12.sp, c.muted) }
    }
}

@Composable
private fun Figure(figure: StakeFigure, look: WalletsLook) {
    val label = Line(figure.label, kitType(13.sp), look.text.muted)
    val value = Line(figure.value, kitType(14.sp, bold = true), look.text.ink)
    Sides(listOf(label), listOf(value), Modifier.semantics(mergeDescendants = true) {})
    KitHairline(look.text.line)
}

/** A text of a row, in [style] and [color]. */
private class Line(val text: String, val style: TextStyle, val color: Int)

/**
 * A row of the page: the [words] and beside them the [amounts], as wide as the widest of these, each line aligned to
 * the end. When that would leave the words so little room that one of them breaks (large type), the amounts go under
 * them.
 */
@Composable
private fun Sides(words: List<Line>, amounts: List<Line>, modifier: Modifier) {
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
private fun Lines(lines: List<Line>, align: TextAlign? = null) {
    for (line in lines) KitLabel(line.text, line.style, line.color, align = align)
}

@Composable
private fun Group(group: StakeGroup, look: WalletsLook) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        val open = group.open
        val title =
            if (open == null) Modifier else Modifier.kitRowTap(look.rows, look.motion.asBoolean) { open.run() }
        Box(title.padding(bottom = kitPixels(ROW_DP))) {
            StateHead(group.title, group.total, look.text.ink, look.text, group.brand)
        }
        group.note?.let { KitSpaced(it, 12.sp, look.text.muted) }
        KitHairline(look.text.line)
        for (row in group.rows) Position(row, look)
    }
}

@Composable
private fun Position(row: StakeRow, look: WalletsLook) {
    val c = look.text
    val open = row.open
    val touch = if (open == null) {
        Modifier.semantics(mergeDescendants = true) { contentDescription = row.spoken }.focusable()
    } else {
        Modifier.kitRowTap(look.rows, look.motion.asBoolean) { open.run() }
            .semantics { contentDescription = row.spoken }
    }
    val words = listOf(Line(row.asset, kitType(14.sp, bold = true), c.ink)) +
        row.lines.map { Line(it, kitType(12.sp), c.muted) }
    val amounts = listOfNotNull(
        Line(row.value, kitType(14.sp, bold = true), c.ink), row.quantity?.let { Line(it, kitType(12.sp), c.muted) },
    )
    Sides(words, amounts, touch)
    KitHairline(c.line)
}
