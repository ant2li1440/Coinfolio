package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.WalletHoldings
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.wallets.AddressActions
import com.coinfolio.portfolio.ui.wallets.AddressBlock
import com.coinfolio.portfolio.ui.wallets.AddressHead
import com.coinfolio.portfolio.ui.wallets.ConnectPage
import com.coinfolio.portfolio.ui.wallets.ConnectView
import com.coinfolio.portfolio.ui.wallets.WalletActions
import com.coinfolio.portfolio.ui.wallets.WalletKind
import com.coinfolio.portfolio.ui.wallets.WalletPage
import com.coinfolio.portfolio.ui.wallets.WalletView

/**
 * What the pages read the wallets by: what [state] says now; [refresh], which reads every address again; and whether
 * this is under way ([busy]).
 */
internal class WalletReading(val state: () -> WalletsState, val refresh: () -> Unit, val busy: () -> Boolean)

/**
 * The pages of the wallets: of one connected wallet, what it is worth and holds, the portfolio it is counted in
 * ([counting]), its addresses and its buttons; and of a kind of wallet, how to connect one. Both show what [reading]
 * says now.
 */
internal class WalletPages(
    private val context: Context,
    private val host: WalletsHost,
    private val blocks: WalletBlocks,
    private val counting: WalletCounting,
    private val reading: WalletReading,
) {
    private val follow = FollowForm(context, host)
    private val forms = WalletForms(context, host, follow)

    /** What the page of the wallet [id] is titled; null when it is connected no more. */
    fun title(id: String): String? = connected(id)?.let { reading.state().title(context, it) }

    /** The page of the wallet [id] under its heading; null when it is connected no more. */
    fun wallet(id: String): PagePart? {
        val wallet = connected(id) ?: return null
        val state = reading.state()
        val busy = reading.busy()
        val title = state.title(context, wallet)
        val add = follow.action(wallet.id, wallet.wallet)
        val own = state.of(id)
        val view = WalletView(
            kind(wallet.wallet),
            blocks.worth(state, wallet, busy) { coin, counted -> counting.choose(wallet, coin, counted) },
            counting.place(state, wallet),
            WalletActions(
                button(R.string.refresh, text(R.string.refresh_addresses), !busy) { reading.refresh() },
                button(R.string.follow_address) { add() },
                button(R.string.rename, text(R.string.rename_named, title)) { forms.rename(wallet) },
                button(R.string.disconnect, text(R.string.disconnect_named, title)) { forms.disconnect(wallet) },
            ),
            own.map { address(state, it, own.size > 1) },
            listOf(text(R.string.only_added_addresses)),
        )
        return WalletPage.part(view, host.look())
    }

    /** The page that connects a wallet of [wallet]'s kind, under its heading. */
    fun connection(wallet: Wallet): PagePart {
        val state = reading.state()
        val connected = state.wallets.filter { it.wallet == wallet }
        val name = wallet.title
        val steps = listOfNotNull(
            if (name == null) text(R.string.connect_step_open_any) else text(R.string.connect_step_open, name),
            text(R.string.connect_step_copy),
            text(R.string.connect_step_key).takeIf { wallet.group == WalletGroup.HARDWARE || name == null },
            text(R.string.connect_step_paste, text(R.string.add_address_by_hand)),
        )
        val byHand = PageAction(
            ButtonLabel(text(R.string.add_address_by_hand), null),
            host.buttonLook(true),
            true,
        ) { follow.ask(wallet) }
        val notes = listOf(R.string.connect_never, R.string.only_added_addresses, R.string.wallets_how_read)
        val tone = host.look().text.ink
        val view = ConnectView(
            kind(wallet),
            listOf(byHand),
            steps,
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
