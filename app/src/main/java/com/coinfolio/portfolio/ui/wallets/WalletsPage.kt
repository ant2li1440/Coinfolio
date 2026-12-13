package com.coinfolio.portfolio.ui.wallets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.exchanges.Balance
import com.coinfolio.portfolio.ui.exchanges.BalanceLine
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/*
 * The «Адреса» part of the «Биржи» page, under the exchanges and drawn as they are: the same type, spacing, rules and
 * buttons. It only draws: WalletsScreen works out what each followed address shows and what its buttons do.
 */

/** Space above the part and each address, above a title row, above a total and between two buttons (dp). */
private const val BLOCK_DP = 18
private const val HEAD_DP = 12
private const val TOTAL_DP = 6
private const val GAP_DP = 8

/**
 * The top of the part: its [follow] and [refresh] buttons, what a refresh under way says ([note]), and why the last
 * refresh could not price the coins ([error]).
 */
class WalletsTop(val follow: PageAction, val refresh: PageAction, val note: String?, val error: String?)

/** Which address a block is: its [title] (its name, or the address cut short), its [networks] and the [address]. */
class AddressHead(val title: String, val networks: String, val address: String)

/**
 * What an address showed: the networks that could not be read ([error]), what it is worth ([total]) and the [note]
 * under it: when it was read, and its coins without a price.
 */
class AddressWorth(val error: String?, val total: String?, val note: String?)

/** A followed address: which it is ([head]), what it showed ([worth]), its [rename] and [forget] buttons, its coins. */
class AddressBlock(
    val head: AddressHead,
    val worth: AddressWorth,
    val rename: PageAction,
    val forget: PageAction,
    val balances: List<BalanceLine>,
)

/** The «Адреса» part of the «Биржи» page, for the page's Compose view. */
class WalletsPage {
    /** The part: its [top], then [blocks] in order; [motion] (the app's motion) shrinks a held button. */
    fun part(top: WalletsTop, blocks: List<AddressBlock>, colors: ExchangesColors, motion: BooleanSupplier): PagePart =
        object : PagePart {
            @Composable
            override fun Content() = Part(top, blocks, colors, motion)
        }
}

@Composable
private fun Part(top: WalletsTop, blocks: List<AddressBlock>, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        KitHairline(c.line)
        Row(Modifier.fillMaxWidth().padding(top = kitPixels(HEAD_DP)), verticalAlignment = KitCenterVertically) {
            KitLabel(appText(R.string.wallets_title), kitType(24.sp), c.ink, Modifier.weight(1f))
            KitOverline(appText(R.string.wallets_read_only), c.positive, wrapped = true)
        }
        KitSpaced(appText(R.string.wallets_intro), 13.sp, c.muted)
        Halves(top.follow, top.refresh, motion)
        top.note?.let { KitSpaced(it, 12.sp, c.muted) }
        top.error?.let { KitSpaced(it, 12.sp, c.error) }
        for (block in blocks) Block(block, c, motion)
        KitSpaced(appText(R.string.wallets_footer), 12.sp, c.muted)
    }
}

/** An address: a rule, its title and networks, the address, what could not be read, its total, buttons and coins. */
@Composable
private fun Block(block: AddressBlock, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        KitHairline(c.line)
        Row(Modifier.fillMaxWidth().padding(top = kitPixels(HEAD_DP)), verticalAlignment = KitCenterVertically) {
            KitLabel(block.head.title, kitType(24.sp), c.ink, Modifier.weight(1f))
            KitOverline(block.head.networks, c.muted, wrapped = true)
        }
        KitSpaced(block.head.address, 12.sp, c.muted)
        val worth = block.worth
        worth.error?.let { KitSpaced(it, 12.sp, c.error) }
        worth.total?.let { KitLabel(it, kitType(30.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
        worth.note?.let { KitSpaced(it, if (worth.total != null) 12.sp else 13.sp, c.muted) }
        Halves(block.rename, block.forget, motion)
        for (line in block.balances) Balance(line, c)
    }
}

/** Two buttons side by side with a gap between them, as an exchange's «Обновить» and «Отключить». */
@Composable
private fun Halves(first: PageAction, second: PageAction, motion: BooleanSupplier) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        KitPageAction(first, motion, Modifier.weight(1f))
        Spacer(Modifier.width(kitPixels(GAP_DP)))
        KitPageAction(second, motion, Modifier.weight(1f))
    }
}
