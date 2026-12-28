package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.connect.Protocol
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction

/**
 * The ways to connect a wallet of each kind, as its page offers them: through its own app ([connection]) where that can
 * be asked for the address, with a code for a wallet on another phone where it takes one, and always by an address
 * typed by hand ([follow]). A way that is not there is not named.
 */
internal class WalletWays(
    private val context: Context,
    private val host: WalletsHost,
    private val follow: FollowForm,
    private val connection: AppConnection,
) {
    private val owners = OwnerQuestion(context, host)

    /** The buttons that connect a wallet of [wallet]'s kind, the main one first. */
    fun of(wallet: Wallet): List<PageAction> {
        val app = WalletApp.of(wallet)
        val byHand = action(text(R.string.add_address_by_hand), app?.whole != true) { follow.ask(wallet) }
        if (app == null) return listOf(byHand)
        val through = action(label(app), app.whole) { owners.ask(wallet) { connection.open(app, it) } }
        val code = action(text(R.string.connect_by_qr), false) { owners.ask(wallet) { connection.showCode(app, it) } }
            .takeIf { app.protocol is Protocol.Ton }
        return if (app.whole) listOfNotNull(through, code, byHand) else listOfNotNull(byHand, through, code)
    }

    /** That the answer of the wallet's app is waited for; null when it is not. */
    fun status(wallet: Wallet): String? =
        connection.waiting?.takeIf { it.wallet == wallet }?.let { text(R.string.waiting_for_wallet, named(it)) }

    /** What to do in turn: with the wallet's app, or, where it cannot be asked for most of it, by hand. */
    fun steps(wallet: Wallet): List<String> {
        val app = WalletApp.of(wallet)?.takeIf { it.whole }
        val name = wallet.title
        return if (app != null) {
            val tap = text(R.string.connect_app_open, label(app))
            if (app.protocol == Protocol.Trezor) {
                listOf(tap, text(R.string.connect_trezor_agree), text(R.string.connect_trezor_back))
            } else {
                listOf(tap, text(R.string.connect_app_agree), text(R.string.connect_app_back))
            }
        } else {
            listOfNotNull(
                if (name == null) text(R.string.connect_step_open_any) else text(R.string.connect_step_open, name),
                text(R.string.connect_step_copy),
                text(R.string.connect_step_key).takeIf { wallet.group == WalletGroup.HARDWARE || name == null },
                text(R.string.connect_step_paste, text(R.string.add_address_by_hand)),
            )
        }
    }

    /** What the app of [wallet] does not tell: other accounts and networks; null when there is no app to ask. */
    fun limit(wallet: Wallet): String? = WalletApp.of(wallet)?.let { app ->
        val network = network(app)
        if (network == null) text(R.string.trezor_tells) else text(R.string.app_tells_one, named(app), network)
    }

    /** What the button that adds an address to [wallet] does: asks which way when there are several. */
    fun add(wallet: ConnectedWallet) {
        val app = WalletApp.of(wallet.wallet)
        val byHand = follow.action(wallet.id, wallet.wallet)
        if (app == null) return byHand()
        val ways = listOf(text(R.string.add_through_app, named(app)), text(R.string.add_address_by_hand))
        host.question().setTitle(text(R.string.add_address_how))
            .setItems(ways.toTypedArray()) { _, index -> if (index == 0) connection.open(app, wallet.id) else byHand() }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun label(app: WalletApp): String =
        network(app)?.takeIf { !app.whole }?.let { text(R.string.connect_address_of, it) }
            ?: text(R.string.connect_exchange, named(app))

    private fun named(app: WalletApp): String = app.wallet.shownTitle(context)

    /** The network whose address [app] tells, by its own name; null when it tells of several. */
    private fun network(app: WalletApp): String? = when (app.protocol) {
        Protocol.Phantom -> "Solana"
        Protocol.Trezor -> null
        is Protocol.Ton -> "TON"
    }

    private fun action(title: String, main: Boolean, tap: () -> Unit) =
        PageAction(ButtonLabel(title, null), host.buttonLook(main), true) { tap() }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
