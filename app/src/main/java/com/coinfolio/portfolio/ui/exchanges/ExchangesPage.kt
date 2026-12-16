package com.coinfolio.portfolio.ui.exchanges

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitOverlineType
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/*
 * The «Биржи» page drawn by Compose, as the page of Views (ExchangesScreen) drew it before: the same
 * type, spacing, rules and buttons, so it looks the same to the pixel. It only draws: ExchangesScreen
 * works out what each exchange shows and what its buttons do.
 */

/** Space above each exchange, above its title row, above its total and between its two buttons (dp). */
private const val BLOCK_DP = 18
private const val HEAD_DP = 12
private const val TOTAL_DP = 6
private const val GAP_DP = 8

/** Space above and below a balance and around a button of its own row (dp). */
private const val BALANCE_DP = 9
private const val BUTTON_MARGIN_DP = 4

/**
 * The page's colours (ViewKit's): its text [ink], [muted] text, [line] of the rules, the [positive] of a
 * connected exchange, and the colour of an exchange's [error] (muted while amounts are hidden).
 */
class ExchangesColors(val ink: Int, val muted: Int, val line: Int, val positive: Int, val error: Int)

/**
 * A balance on the exchange: its [asset] and [quantity] on the left, its [value] and what the portfolio
 * records ([detail]) on the right. A screen reader hears the row as one, by [spoken].
 */
class BalanceLine(val asset: String, val quantity: String, val value: String, val detail: String, val spoken: String)

/**
 * What a connected exchange shows: its [total] and the [note] under it (when there is no total yet, only
 * a note that it loads, or nothing), its [refresh] and [disconnect] buttons and its [balances].
 */
class Holdings(
    val total: String?,
    val note: String?,
    val refresh: PageAction,
    val disconnect: PageAction,
    val balances: List<BalanceLine>,
)

/**
 * One exchange on the page: its [title] and the [error] of its last call, then either the [connect]
 * button (not connected) or its [holdings] (connected).
 */
class ExchangeBlock(val title: String, val error: String?, val connect: PageAction?, val holdings: Holdings?)

/** The «Биржи» page under its heading, for the page's Compose view. */
class ExchangesPage {
    /** The page's part: [blocks] in order; [motion] (the app's motion) shrinks a held button. */
    fun part(blocks: List<ExchangeBlock>, colors: ExchangesColors, motion: BooleanSupplier): PagePart =
        object : PagePart {
            @Composable
            override fun Content() = Page(blocks, colors, motion)
        }
}

@Composable
private fun Page(blocks: List<ExchangeBlock>, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth()) {
        KitSpaced(appText(R.string.exchanges_intro), 13.sp, c.muted)
        for (block in blocks) Block(block, c, motion)
        KitSpaced(appText(R.string.exchanges_footer), 12.sp, c.muted)
    }
}

/** An exchange: a rule, its title with whether it is connected, its error, then what it has or its button. */
@Composable
private fun Block(block: ExchangeBlock, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        KitHairline(c.line)
        val connected = block.holdings != null
        Head(
            block.title,
            appText(if (connected) R.string.connected_read_only else R.string.not_connected),
            if (connected) c.positive else c.muted,
            c,
        )
        block.error?.let { KitSpaced(it, 12.sp, c.error) }
        block.connect?.let { KitPageAction(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
        block.holdings?.let { HoldingsPart(it, c, motion) }
    }
}

/**
 * The exchange's [title] with whether it is connected ([state], in [color]) at the end of its line; under it when the
 * two do not fit side by side (with the system's type much larger, the title would get a letter a line).
 */
@Composable
private fun Head(title: String, state: String, color: Int, c: ExchangesColors) {
    val titleType = kitType(24.sp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = kitPixels(HEAD_DP))) {
        val measurer = rememberTextMeasurer()
        val side = remember(title, state, constraints.maxWidth, measurer) {
            val stateWidth = measurer.measure(state.uppercase(Texts.locale()), KitOverlineType, softWrap = false)
            measurer.measure(title, titleType, softWrap = false).size.width + stateWidth.size.width <=
                constraints.maxWidth
        }
        if (side) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
                KitLabel(title, titleType, c.ink, Modifier.weight(1f))
                KitOverline(state, color, wrapped = true)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                KitLabel(title, titleType, c.ink)
                KitOverline(state, color)
            }
        }
    }
}

@Composable
private fun HoldingsPart(holdings: Holdings, c: ExchangesColors, motion: BooleanSupplier) {
    holdings.total?.let { KitLabel(it, kitType(30.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
    holdings.note?.let { KitSpaced(it, if (holdings.total != null) 12.sp else 13.sp, c.muted) }
    // Two halves with a gap between them: the gap is not part of either half (a LinearLayout margin).
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        KitPageAction(holdings.refresh, motion, Modifier.weight(1f))
        Spacer(Modifier.width(kitPixels(GAP_DP)))
        KitPageAction(holdings.disconnect, motion, Modifier.weight(1f))
    }
    for (line in holdings.balances) Balance(line, c)
}

/**
 * A balance and a rule under it; a screen reader stops on the whole row and hears [BalanceLine.spoken]. The followed
 * addresses' coins are drawn so too (WalletsPage).
 */
@Composable
internal fun Balance(line: BalanceLine, c: ExchangesColors) {
    Row(
        Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = line.spoken }
            .focusable()
            .padding(vertical = kitPixels(BALANCE_DP)),
    ) {
        Column(Modifier.weight(1f)) {
            KitLabel(line.asset, kitType(14.sp, bold = true), c.ink)
            KitLabel(line.quantity, kitType(12.sp), c.muted)
        }
        // As wide as its widest line (a wrap_content LinearLayout), each line aligned to the end.
        Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.End) {
            KitLabel(line.value, kitType(14.sp, bold = true), c.ink, align = TextAlign.End)
            KitLabel(line.detail, kitType(12.sp), c.muted, align = TextAlign.End)
        }
    }
    KitHairline(c.line)
}
