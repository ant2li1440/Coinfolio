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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitBrand
import com.coinfolio.portfolio.ui.kit.KitBrandSign
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitOverlineType
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitRowTap
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/*
 * The exchanges, drawn by Compose. The «Биржи» tab of «Биржи и кошельки» (in the settings) is where exchanges are
 * connected and disconnected, and shows nothing an exchange holds. The page of one exchange (opened from the home
 * page) shows what that exchange holds, and no other exchange. They only draw: ExchangesScreen works out what each
 * shows and what its buttons do.
 */

/** Space above each exchange, above its title row and above its total (dp). */
private const val BLOCK_DP = 18
private const val HEAD_DP = 12
private const val TOTAL_DP = 6

/** The sign before the title of an exchange or of a wallet, and the space between the two (dp). */
private const val SIGN_DP = 30
private const val SIGN_GAP_DP = 10

/** Space above the line that says whether the exchange of a page is connected (dp). */
private const val STATE_DP = 6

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
 * records ([detail]) on the right. A screen reader hears the row as one, by [spoken]. A tap on it runs [open] (the
 * page of the coin it is); with none, as for an asset that is no coin the app knows, the row is not for tapping.
 */
class BalanceLine @JvmOverloads constructor(
    val asset: String,
    val quantity: String,
    val value: String,
    val detail: String,
    val spoken: String,
    val open: Runnable? = null,
)

/**
 * What a connected exchange holds: its [total] and the [note] under it (when there is no total yet, only a note that
 * it loads, or nothing), its [refresh] button and its [balances].
 */
class Holdings(val total: String?, val note: String?, val refresh: PageAction, val balances: List<BalanceLine>)

/**
 * One exchange on the «Биржи» page: its [title], whether it is [connected], the [error] of its last call and its
 * one button ([action]): «Подключить …», or «Отключить»; before its title its sign ([brand]), when it has one.
 */
class ExchangeBlock @JvmOverloads constructor(
    val title: String,
    val connected: Boolean,
    val error: String?,
    val action: PageAction,
    val brand: KitBrand? = null,
)

/**
 * The portfolio an exchange is counted in, [said] in a line over its balances, where it is seen without scrolling a
 * long list of them; under the line the button that counts the exchange in another portfolio ([move]): in the open
 * one, when it is counted elsewhere, or in one to be chosen; null when the account has no other portfolio.
 */
class ExchangePlace(val said: String, val move: PageAction?)

/**
 * The page of one exchange: the [error] of its last call, then what it holds ([holdings]), with the portfolio it is
 * counted in over its balances ([place]), or, when it is not connected (any more), the button that connects it
 * ([connect]); under them the [footer], which says what being counted in a portfolio means, or none. [touch]: the
 * colours of a balance that a tap opens, held or focused.
 */
class ExchangeView @JvmOverloads constructor(
    val error: String?,
    val connect: PageAction?,
    val holdings: Holdings?,
    val footer: String?,
    val place: ExchangePlace? = null,
    val touch: KitColors? = null,
)

/** Space above the heading of a section of what a search found (dp). */
private const val FOUND_DP = 14

/**
 * The heading of a section of what the search of «Биржи и кошельки» found («Биржи», «Аппаратные кошельки»,
 * «Криптокошельки»): [title] in small capitals, in [color].
 */
fun foundHeading(title: String, color: Int): PagePart = object : PagePart {
    @Composable
    override fun Content() = KitOverline(title, color, Modifier.padding(top = kitPixels(FOUND_DP)))
}

/** The pages of the exchanges under their headings, for the page's Compose view. */
class ExchangesPage {
    /**
     * «Биржи»: what the tab says of its exchanges ([intro]; none over the exchanges a search found), then [blocks] in
     * order; [motion] (the app's motion) shrinks a held button.
     */
    fun part(blocks: List<ExchangeBlock>, intro: Boolean, colors: ExchangesColors, motion: BooleanSupplier): PagePart =
        object : PagePart {
            @Composable
            override fun Content() = Page(blocks, intro, colors, motion)
        }

    /** The page of one exchange: what [view] says of it. */
    fun exchangePart(view: ExchangeView, colors: ExchangesColors, motion: BooleanSupplier): PagePart =
        object : PagePart {
            @Composable
            override fun Content() = Exchange(view, colors, motion)
        }
}

@Composable
private fun Page(blocks: List<ExchangeBlock>, intro: Boolean, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth()) {
        if (intro) KitSpaced(appText(R.string.exchanges_intro), 13.sp, c.muted)
        for (block in blocks) Block(block, c, motion)
    }
}

/** An exchange: a rule, its title with whether it is connected, its error, then its button. */
@Composable
private fun Block(block: ExchangeBlock, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        KitHairline(c.line)
        StateHead(
            block.title,
            appText(if (block.connected) R.string.connected_read_only else R.string.not_connected),
            if (block.connected) c.positive else c.muted,
            c,
            block.brand,
        )
        block.error?.let { KitSpaced(it, 12.sp, c.error) }
        KitPageAction(block.action, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
    }
}

/**
 * One exchange: whether it is connected, its error, what it holds (with the portfolio it is counted in and the button
 * that moves it over the balances) or the button that connects it, and the note under them.
 */
@Composable
private fun Exchange(view: ExchangeView, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth()) {
        val connected = view.holdings != null
        KitOverline(
            appText(if (connected) R.string.connected_read_only else R.string.not_connected),
            if (connected) c.positive else c.muted,
            Modifier.padding(top = kitPixels(STATE_DP)),
        )
        view.error?.let { KitSpaced(it, 12.sp, c.error) }
        view.connect?.let { KitPageAction(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
        view.holdings?.let { HoldingsPart(it, view, c, motion) }
        view.footer?.let { KitSpaced(it, 12.sp, c.muted) }
    }
}

/**
 * The exchange's [title], after its sign ([brand]) when it has one, with whether it is connected ([state], in
 * [color]) at the end of its line; under it when the two do not fit side by side (with the system's type much larger,
 * the title would get a letter a line). A wallet's title with how many addresses it has is drawn so too (WalletsPage).
 */
@Composable
internal fun StateHead(title: String, state: String, color: Int, c: ExchangesColors, brand: KitBrand? = null) {
    val titleType = kitType(24.sp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = kitPixels(HEAD_DP))) {
        val measurer = rememberTextMeasurer()
        val sign = if (brand == null) 0 else with(LocalDensity.current) { (SIGN_DP + SIGN_GAP_DP).dp.roundToPx() }
        val side = remember(title, state, constraints.maxWidth, measurer, sign) {
            val stateWidth = measurer.measure(state.uppercase(Texts.locale()), KitOverlineType, softWrap = false)
            sign + measurer.measure(title, titleType, softWrap = false).size.width + stateWidth.size.width <=
                constraints.maxWidth
        }
        if (side) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
                Named(title, brand, c, Modifier.weight(1f))
                KitOverline(state, color, wrapped = true)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Named(title, brand, c)
                KitOverline(state, color)
            }
        }
    }
}

/** The [title] of an exchange or of a wallet after its sign ([brand]); the title alone without one. */
@Composable
private fun Named(title: String, brand: KitBrand?, c: ExchangesColors, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = KitCenterVertically) {
        if (brand != null) {
            KitBrandSign(brand, SIGN_DP, c.line, c.muted)
            Spacer(Modifier.width(SIGN_GAP_DP.dp))
        }
        KitLabel(title, kitType(24.sp), c.ink, Modifier.weight(1f))
    }
}

/**
 * The total, when it was read and the button that reads it anew; the exchange's place ([view]); then the balances,
 * those of a coin the app knows opening its page on a tap.
 */
@Composable
private fun HoldingsPart(holdings: Holdings, view: ExchangeView, c: ExchangesColors, motion: BooleanSupplier) {
    val place = view.place
    holdings.total?.let { KitLabel(it, kitType(30.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
    holdings.note?.let { KitSpaced(it, if (holdings.total != null) 12.sp else 13.sp, c.muted) }
    KitPageAction(holdings.refresh, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
    place?.let {
        KitSpaced(it.said, 13.sp, c.ink)
        it.move?.let { move -> KitPageAction(move, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
    }
    if (holdings.balances.isNotEmpty()) KitHairline(c.line)
    for (line in holdings.balances) Balance(line, c, view.touch, motion)
}

/**
 * A balance and a rule under it; a screen reader stops on the whole row and hears [BalanceLine.spoken]. A balance with
 * something to open ([BalanceLine.open]) is a row a tap opens, in the colours of [touch] (kitRowTap), as large as the
 * others.
 */
@Composable
internal fun Balance(line: BalanceLine, c: ExchangesColors, touch: KitColors? = null, motion: BooleanSupplier? = null) {
    val open = line.open
    val row = if (open == null || touch == null) {
        Modifier.semantics(mergeDescendants = true) { contentDescription = line.spoken }.focusable()
    } else {
        Modifier.kitRowTap(touch, motion?.asBoolean == true) { open.run() }
            .semantics { contentDescription = line.spoken }
    }
    BalanceText(line, c.ink, c.muted, row)
    KitHairline(c.line)
}

/** The four texts of a balance, in [ink] and, under them, in [muted]; [modifier] tells what the row does. */
@Composable
internal fun BalanceText(line: BalanceLine, ink: Int, muted: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = kitPixels(BALANCE_DP))) {
        Column(Modifier.weight(1f)) {
            KitLabel(line.asset, kitType(14.sp, bold = true), ink)
            KitLabel(line.quantity, kitType(12.sp), muted)
        }
        // As wide as its widest line (a wrap_content LinearLayout), each line aligned to the end.
        Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.End) {
            KitLabel(line.value, kitType(14.sp, bold = true), ink, align = TextAlign.End)
            KitLabel(line.detail, kitType(12.sp), muted, align = TextAlign.End)
        }
    }
}
