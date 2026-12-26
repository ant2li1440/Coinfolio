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
import com.coinfolio.portfolio.ui.exchanges.Balance
import com.coinfolio.portfolio.ui.exchanges.BalanceLine
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.exchanges.StateHead
import com.coinfolio.portfolio.ui.kit.KitBrand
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
 * A tab of wallets on the «Биржи и кошельки» page («Аппаратные», «Криптокошельки»), drawn as the exchanges of the
 * first tab are: the same type, spacing, rules and buttons. Each wallet has the addresses followed as its own under
 * its title. It only draws: WalletsScreen works out what each wallet and address shows and what its buttons do.
 */

/** Space above each wallet, above an address of it, above an address's total and between two buttons (dp). */
private const val BLOCK_DP = 18
private const val ADDRESS_DP = 14
private const val TOTAL_DP = 6
private const val GAP_DP = 8

/** Space above and below a button that has a row of its own (dp), as an exchange's. */
private const val BUTTON_MARGIN_DP = 4

/**
 * The top of a tab: what it says of its wallets ([intro]), the button that reads every address again ([refresh], none
 * while the tab has no address), what a refresh under way says ([note]), and why the last refresh could not price the
 * coins ([error]).
 */
class WalletsTop(val intro: String, val refresh: PageAction?, val note: String?, val error: String?)

/** Which address a block is: its [title] (its name, or the address cut short), its [networks] and the [address]. */
class AddressHead(val title: String, val networks: String, val address: String)

/**
 * What an address showed: the networks that could not be read ([error]), what it is worth ([total]) and the [note]
 * under it: when it was read, and its coins without a price.
 */
class AddressWorth(val error: String?, val total: String?, val note: String?)

/** An address's buttons: they [rename] it, stop following it ([forget]) and mark it as another wallet's ([move]). */
class AddressActions(val rename: PageAction, val forget: PageAction, val move: PageAction)

/** A followed address: which it is ([head]), what it showed ([worth]), its buttons ([actions]) and its coins. */
class AddressBlock(
    val head: AddressHead,
    val worth: AddressWorth,
    val actions: AddressActions,
    val balances: List<BalanceLine>,
)

/**
 * A wallet of a tab: its [title], how many addresses are followed as its own ([state]; [followed] when any is), those
 * [addresses], and the button that follows one more ([follow]); before its title its sign ([brand]).
 */
class WalletBlock(
    val title: String,
    val state: String,
    val followed: Boolean,
    val addresses: List<AddressBlock>,
    val follow: PageAction,
    val brand: KitBrand? = null,
)

/** A tab of wallets, or the wallets a search found, for the page's Compose view. */
class WalletsPage {
    /**
     * The part: its [top] (none over what a search found), then [wallets] in order, then what is said under them
     * ([footer]); [motion] (the app's motion) shrinks a held button.
     */
    fun part(
        top: WalletsTop?,
        wallets: List<WalletBlock>,
        footer: List<String>,
        colors: ExchangesColors,
        motion: BooleanSupplier,
    ): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                top?.let { Top(it, colors, motion) }
                for (wallet in wallets) Wallet(wallet, colors, motion)
                for (line in footer) KitSpaced(line, 12.sp, colors.muted)
            }
        }
    }
}

@Composable
private fun Top(top: WalletsTop, c: ExchangesColors, motion: BooleanSupplier) {
    KitSpaced(top.intro, 13.sp, c.muted)
    top.refresh?.let { KitPageAction(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
    top.note?.let { KitSpaced(it, 12.sp, c.muted) }
    top.error?.let { KitSpaced(it, 12.sp, c.error) }
}

/** A wallet: a rule, its title with how many addresses it has, the addresses, then the button that follows one. */
@Composable
private fun Wallet(wallet: WalletBlock, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(BLOCK_DP))) {
        KitHairline(c.line)
        StateHead(wallet.title, wallet.state, if (wallet.followed) c.positive else c.muted, c, wallet.brand)
        for (address in wallet.addresses) Address(address, c, motion)
        KitPageAction(wallet.follow, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
    }
}

/** An address of a wallet: its title and networks, the address, what could not be read, its total, buttons, coins. */
@Composable
private fun Address(block: AddressBlock, c: ExchangesColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(ADDRESS_DP))) {
        // The name has the whole line: beside the networks a long one broke in the middle of a word.
        KitLabel(block.head.title, kitType(17.sp, bold = true), c.ink)
        KitOverline(block.head.networks, c.muted, wrapped = true)
        KitSpaced(block.head.address, 12.sp, c.muted)
        val worth = block.worth
        worth.error?.let { KitSpaced(it, 12.sp, c.error) }
        worth.total?.let { KitLabel(it, kitType(24.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
        worth.note?.let { KitSpaced(it, if (worth.total != null) 12.sp else 13.sp, c.muted) }
        Halves(block.actions.rename, block.actions.forget, motion)
        KitPageAction(block.actions.move, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
        if (block.balances.isNotEmpty()) KitHairline(c.line)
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
