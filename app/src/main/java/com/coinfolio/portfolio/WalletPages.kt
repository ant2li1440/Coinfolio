package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletHoldings
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.data.wallets.moves.AddressMoves
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.wallets.AddressActions
import com.coinfolio.portfolio.ui.wallets.AddressBlock
import com.coinfolio.portfolio.ui.wallets.AddressHead
import com.coinfolio.portfolio.ui.wallets.ConnectPage
import com.coinfolio.portfolio.ui.wallets.ConnectView
import com.coinfolio.portfolio.ui.wallets.ConnectWays
import com.coinfolio.portfolio.ui.wallets.WalletActions
import com.coinfolio.portfolio.ui.wallets.WalletKind
import com.coinfolio.portfolio.ui.wallets.WalletLists
import com.coinfolio.portfolio.ui.wallets.WalletMoves
import com.coinfolio.portfolio.ui.wallets.WalletPage
import com.coinfolio.portfolio.ui.wallets.WalletView

/**
 * What the pages read the wallets by: what [state] says now; [refresh], which reads every address again; whether this
 * is under way ([busy]); and the last [moves] known, by address.
 */
internal class WalletReading(
    val state: () -> WalletsState,
    val refresh: () -> Unit,
    val busy: () -> Boolean,
    val moves: () -> Map<String, AddressMoves>,
)

/**
 * The pages of the wallets: of one connected wallet, what it is worth and holds, the portfolio it is counted in
 * ([counting]), its addresses and its buttons; and of a kind of wallet, how to connect one ([connection] asks its app).
 * Both show what [reading] says now.
 */
internal class WalletPages(
    private val context: Context,
    private val host: WalletsHost,
    private val blocks: WalletBlocks,
    private val counting: WalletCounting,
    private val reading: WalletReading,
    connection: AppConnection,
) {
    private val follow = FollowForm(context, host)
    private val ways = WalletWays(context, host, follow, connection)
    private val forms = WalletForms(context, host, follow)
    private val rows = WalletMoveRows(context) { host.amountsHidden() }

    /** The wallets whose moves are all shown, by id. */
    private val opened = HashSet<String>()

    /** What the page of the wallet [id] is titled; null when it is connected no more. */
    fun title(id: String): String? = connected(id)?.let { reading.state().title(context, it) }

    /** The page of the wallet [id] under its heading; null when it is connected no more. */
    fun wallet(id: String): PagePart? {
        val wallet = connected(id) ?: return null
        val state = reading.state()
        val busy = reading.busy()
        val title = state.title(context, wallet)
        val own = state.of(id)
        val view = WalletView(
            kind(wallet.wallet),
            blocks.worth(state, wallet, busy) { coin, counted -> counting.choose(wallet, coin, counted) },
            counting.place(state, wallet),
            WalletActions(
                button(R.string.refresh, text(R.string.refresh_addresses), !busy) { reading.refresh() },
                button(R.string.follow_address) { ways.add(wallet) },
                button(R.string.rename, text(R.string.rename_named, title)) { forms.rename(wallet) },
                button(R.string.disconnect, text(R.string.disconnect_named, title)) { forms.disconnect(wallet) },
            ),
            WalletLists(moves(id, own), own.map { address(state, it, own.size > 1) }),
            listOf(text(R.string.only_added_addresses)),
        )
        return WalletPage.part(view, host.look())
    }

    /** What came to [own], the addresses of the wallet [id], and left them last, with a button that shows the rest. */
    private fun moves(id: String, own: List<FollowedAddress>): WalletMoves? {
        val look = rows.look(own, reading.moves(), reading.state().prices, id in opened) ?: return null
        val more = button(R.string.wallet_moves_all) {
            opened += id
            host.redraw()
        }
        return WalletMoves(look, more.takeIf { look.left > 0 })
    }

    /** The page that connects a wallet of [wallet]'s kind, under its heading. */
    fun connection(wallet: Wallet): PagePart {
        val state = reading.state()
        val connected = state.wallets.filter { it.wallet == wallet }
        val notes = listOf(R.string.connect_never, R.string.only_added_addresses, R.string.wallets_how_read)
        val tone = host.look().text.ink
        val view = ConnectView(
            kind(wallet),
            ConnectWays(
                ways.of(wallet),
                ways.status(wallet),
                ways.steps(wallet),
                ways.words.limit(wallet),
                ways.elsewhere(wallet),
            ),
            notes.map { text(it) },
            connected.map { one ->
                blocks.row(state, one, counting.note(one), tone) { host.openWallet(one.id) }
            },
        )
        return ConnectPage.part(view, host.look())
    }

    /** Opens the form kept before a recreation (FormMemory) again. */
    fun reopen(args: android.os.Bundle) = forms.reopen(args)

    private fun connected(id: String): ConnectedWallet? = reading.state().wallets.firstOrNull { it.id == id }

    private fun kind(wallet: Wallet): WalletKind {
        val title = wallet.shownTitle(context)
        return WalletKind(title, BrandLogos.wallet(wallet, title))
    }

    /**
     * What [address] of a wallet shows: which it is, its buttons, and what it is worth when its wallet has [several];
     * or that its coins are counted with the account it is one of the addresses of.
     */
    private fun address(state: WalletsState, address: FollowedAddress, several: Boolean): AddressBlock {
        val title = address.title()
        val last = state.readings[address.id]
        val account = state.account(address)
        val note = when {
            account != null -> text(R.string.address_of_account, account.title())
            several -> blocks.total(WalletHoldings.of(listOf(last)), state.prices)
            else -> null
        }
        return AddressBlock(
            AddressHead(title, address.networks(context, last), address.shown()),
            note,
            AddressActions(
                button(R.string.rename, text(R.string.rename_named, title)) { forms.rename(address) },
                button(R.string.stop_following, text(R.string.stop_following_named, title)) { forms.forget(address) },
                button(R.string.move_address, text(R.string.move_address_named, title)) { forms.move(address) },
            ),
        )
    }

    /**
     * A page button titled [title], which runs [tap]; greyed out unless [usable]. A screen reader says it as [said],
     * or by its title: an address's buttons are told from its wallet's by its name.
     */
    private fun button(@StringRes title: Int, said: String? = null, usable: Boolean = true, tap: () -> Unit) =
        PageAction(ButtonLabel(text(title), said), host.buttonLook(false), usable) { tap() }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
