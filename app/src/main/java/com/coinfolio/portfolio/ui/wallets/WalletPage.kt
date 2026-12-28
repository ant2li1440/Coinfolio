package com.coinfolio.portfolio.ui.wallets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.exchanges.Balance
import com.coinfolio.portfolio.ui.exchanges.BalanceLine
import com.coinfolio.portfolio.ui.exchanges.BalanceText
import com.coinfolio.portfolio.ui.exchanges.StateHead
import com.coinfolio.portfolio.ui.kit.KitBrand
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitChecked
import com.coinfolio.portfolio.ui.kit.KitHairline
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.nameCapitals

/*
 * The page of one connected wallet, drawn as the page of an exchange is: the same type, spacing, rules and buttons. It
 * only draws: WalletPages works out what the wallet shows and what its buttons do.
 */

/** Space above an address, above the wallet's total and between two buttons (dp). */
private const val ADDRESS_DP = 14
private const val TOTAL_DP = 6

/** From this system type on, the paired buttons are one under the other. */
private const val STACKED_FROM = 1.3f
internal const val GAP_DP = 8

/** Which address a block is: its [title] (its name, or the address cut short), its [networks] and the [address]. */
class AddressHead(val title: String, val networks: String, val address: String)

/** An address's buttons: they [rename] it, stop following it ([forget]) and make it another wallet's ([move]). */
class AddressActions(val rename: PageAction, val forget: PageAction, val move: PageAction)

/** A followed address: which it is ([head]), what it is worth or why it is not counted ([note]), its [actions]. */
class AddressBlock(val head: AddressHead, val note: String?, val actions: AddressActions)

/** The kind of the wallet: its [title] and its sign ([brand]). */
class WalletKind(val title: String, val brand: KitBrand)

/** A coin of the wallet: its [line], and whether it is [counted] with the wallet, which a tap changes ([choose]). */
class CoinChoice(val line: BalanceLine, val counted: Boolean, val choose: (Boolean) -> Unit)

/**
 * What a wallet holds: the networks that could not be read ([error]), what it is worth ([total]), when it was read and
 * what was found of it ([note]), and its [coins].
 */
class WalletWorth(val error: String?, val total: String?, val note: String, val coins: List<CoinChoice>)

/** The last [lines] of what came and what left, what is to be known of them ([notes]), and how many more are [left]. */
class WalletMovesLook(val lines: List<BalanceLine>, val notes: List<String>, val left: Int)

/** «Последние операции»: what is shown of them ([look]), and the button that shows the rest ([all]), if any is left. */
class WalletMoves(val look: WalletMovesLook, val all: PageAction?)

/** The portfolio the wallet is counted in, [said] over its buttons ([actions]), and what being counted [means]. */
class WalletPlaceLook(val said: String, val actions: List<PageAction>, val means: String?)

/** The wallet's buttons: they [refresh] it, [add] an address to it, [rename] and [disconnect] it. */
class WalletActions(val refresh: PageAction, val add: PageAction, val rename: PageAction, val disconnect: PageAction)

/** The wallet's lists: what came to it and left it last ([moves], null when nothing is known) and its [addresses]. */
class WalletLists(val moves: WalletMoves?, val addresses: List<AddressBlock>)

/**
 * The page of a wallet: its [kind], what it holds ([worth]), the portfolio it is counted in ([place]), its [actions],
 * its [lists], what is said last.
 */
class WalletView(
    val kind: WalletKind,
    val worth: WalletWorth,
    val place: WalletPlaceLook,
    val actions: WalletActions,
    val lists: WalletLists,
    val footer: List<String>,
)

/** The page of a connected wallet under its heading, for the page's Compose view. */
object WalletPage {
    /** The part that shows [view]. */
    fun part(view: WalletView, look: WalletsLook): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                val c = look.text
                val kind = view.kind
                StateHead(kind.title, appText(R.string.wallet_connected), c.positive, c, kind.brand)
                Worth(view, look)
                view.lists.moves?.let { Moves(it, look) }
                WalletsHeading(appText(R.string.wallets_title), look)
                KitHairline(c.line)
                for (address in view.lists.addresses) Address(address, look)
                WalletsHeading(appText(R.string.wallet_itself), look)
                Halves(view.actions.rename, view.actions.disconnect, look)
                for (line in view.footer) KitSpaced(line, 12.sp, c.muted)
            }
        }
    }
}

/**
 * What the wallet is worth and when it was read; the portfolio it is counted in; the buttons that read it again and add
 * an address; then its coins, those counted with it marked.
 */
@Composable
private fun Worth(view: WalletView, look: WalletsLook) {
    val c = look.text
    val worth = view.worth
    worth.total?.let { KitLabel(it, kitType(30.sp), c.ink, Modifier.padding(top = kitPixels(TOTAL_DP))) }
    KitSpaced(worth.note, if (worth.total != null) 12.sp else 13.sp, c.muted)
    worth.error?.let { KitSpaced(it, 12.sp, c.error) }
    KitSpaced(view.place.said, 13.sp, c.ink)
    for (one in view.place.actions) {
        KitPageAction(one, look.motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
    }
    view.place.means?.let { KitSpaced(it, 12.sp, c.muted) }
    Halves(view.actions.refresh, view.actions.add, look)
    if (worth.coins.isEmpty()) return
    WalletsHeading(appText(R.string.wallet_coins), look)
    KitSpaced(appText(R.string.wallet_coins_choice), 12.sp, c.muted)
    KitHairline(c.line)
    for (coin in worth.coins) Coin(coin, look)
}

/** What came to the wallet and left it last, a line each, then the way to the rest and how all this is known. */
@Composable
private fun Moves(moves: WalletMoves, look: WalletsLook) {
    val c = look.text
    WalletsHeading(appText(R.string.wallet_moves), look)
    KitHairline(c.line)
    for (line in moves.look.lines) Balance(line, c)
    moves.all?.let { KitPageAction(it, look.motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP))) }
    for (note in moves.look.notes) KitSpaced(note, 12.sp, c.muted)
}

/** A coin of the wallet after its mark: one left out of the portfolio is written in the muted colour whole. */
@Composable
private fun Coin(coin: CoinChoice, look: WalletsLook) {
    val c = look.text
    KitChecked(coin.counted, coin.line.spoken, coin.choose) {
        BalanceText(coin.line, if (coin.counted) c.ink else c.muted, c.muted)
    }
    KitHairline(c.line)
}

/** An address of the wallet: its title and networks, the address, what it is worth, its buttons and a rule. */
@Composable
private fun Address(block: AddressBlock, look: WalletsLook) {
    val c = look.text
    Column(Modifier.fillMaxWidth().padding(top = kitPixels(ADDRESS_DP))) {
        // The name has the whole line: beside the networks a long one broke in the middle of a word.
        KitLabel(block.head.title, kitType(17.sp, bold = true), c.ink)
        KitOverline(nameCapitals(block.head.networks), c.muted, wrapped = true)
        KitSpaced(block.head.address, 12.sp, c.muted)
        block.note?.let { KitSpaced(it, 13.sp, c.ink) }
        Halves(block.actions.rename, block.actions.forget, look)
        KitPageAction(block.actions.move, look.motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
        KitHairline(c.line)
    }
}

/**
 * Two buttons side by side with a gap between them, as an exchange's «Обновить» and «Отключить»; one under the other
 * at a type so large that half the page is too narrow for a word of theirs.
 */
@Composable
private fun Halves(first: PageAction, second: PageAction, look: WalletsLook) {
    if (LocalDensity.current.fontScale >= STACKED_FROM) {
        for (one in listOf(first, second)) {
            KitPageAction(one, look.motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)))
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = kitPixels(BUTTON_MARGIN_DP)),
        verticalAlignment = KitCenterVertically,
    ) {
        KitPageAction(first, look.motion, Modifier.weight(1f))
        Spacer(Modifier.width(kitPixels(GAP_DP)))
        KitPageAction(second, look.motion, Modifier.weight(1f))
    }
}
