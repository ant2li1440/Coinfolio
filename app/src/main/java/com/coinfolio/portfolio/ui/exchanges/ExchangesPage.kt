package com.coinfolio.portfolio.ui.exchanges

import android.content.Context
import android.view.View
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.ButtonLook
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageButton
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitSpoken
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

/** A page button: what it says, its look, whether it can be [usable] now and what a [tap] does. */
class PageAction(val label: ButtonLabel, val look: ButtonLook, val usable: Boolean, val tap: Runnable)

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

/** The «Биржи» page for the activity's page column. */
class ExchangesPage(private val context: Context) {
    /** The page's view: [blocks] in order; [motion] (the app's motion) shrinks a held button. */
    fun view(blocks: List<ExchangeBlock>, colors: ExchangesColors, motion: BooleanSupplier): View =
        ComposeView(context).apply { setContent { Page(blocks, colors, motion) } }

    companion object {
        const val INTRO = "Подключение только для чтения: Coinfolio видит балансы, " +
            "но не может торговать, переводить или выводить средства. " +
            "Ключи хранятся зашифрованными только на этом телефоне — не в облаке и не в резервной копии."
        const val FOOTER = "Балансы бирж показаны для сверки и не прибавляются к стоимости портфеля: " +
            "купленные там монеты уже учитываются вашими покупками."
        const val CONNECTED = "Подключена · только чтение"
        const val NOT_CONNECTED = "Не подключена"
    }
}

@Composable
private fun Page(blocks: List<ExchangeBlock>, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth()) {
        KitSpaced(ExchangesPage.INTRO, 13.sp, c.muted)
        for (block in blocks) Block(block, c, motion)
        KitSpaced(ExchangesPage.FOOTER, 12.sp, c.muted)
    }
}

/** An exchange: a rule, its title with whether it is connected, its error, then what it has or its button. */
@Composable
private fun Block(block: ExchangeBlock, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        KitHairline(c.line)
        val connected = block.holdings != null
        Row(Modifier.fillMaxWidth().padding(top = kitPixels(HEAD_DP)), verticalAlignment = KitCenterVertically) {
            KitLabel(block.title, kitType(24.sp), c.ink, Modifier.weight(1f))
            KitOverline(
                if (connected) ExchangesPage.CONNECTED else ExchangesPage.NOT_CONNECTED,
                if (connected) c.positive else c.muted,
                wrapped = true,
            )
        }
        block.error?.let { KitSpaced(it, 12.sp, c.error) }
        block.connect?.let { PageButton(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
        block.holdings?.let { HoldingsPart(it, c, motion) }
    }
}

@Composable
private fun HoldingsPart(holdings: Holdings, c: ExchangesColors, motion: BooleanSupplier) {
    holdings.total?.let { KitLabel(it, kitType(30.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
    holdings.note?.let { KitSpaced(it, if (holdings.total != null) 12.sp else 13.sp, c.muted) }
    // Two halves with a gap between them: the gap is not part of either half (a LinearLayout margin).
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        PageButton(holdings.refresh, motion, Modifier.weight(1f))
        Spacer(Modifier.width(kitPixels(GAP_DP)))
        PageButton(holdings.disconnect, motion, Modifier.weight(1f))
    }
    for (line in holdings.balances) Balance(line, c)
}

/**
 * A button cut at its edges, as a page cuts each View: where the surface's rounded edge meets them it is
 * smoothed as it was on the page of Views.
 */
@Composable
private fun PageButton(action: PageAction, motion: BooleanSupplier, modifier: Modifier) {
    Box(modifier.clipToBounds()) {
        KitPageButton(action.label, action.look, action.usable, motion) { action.tap.run() }
    }
}

/** A balance and a rule under it; a screen reader stops on the whole row and hears [BalanceLine.spoken]. */
@Composable
private fun Balance(line: BalanceLine, c: ExchangesColors) {
    Row(
        Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = kitSpoken(line.spoken) }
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
