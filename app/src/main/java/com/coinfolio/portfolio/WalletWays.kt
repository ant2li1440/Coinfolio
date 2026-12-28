package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.Wallet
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

    /** What the page says of the ways. */
    val words = ConnectionWords(context)

    /** The buttons that connect a wallet of [wallet]'s kind, the main one first. */
    fun of(wallet: Wallet): List<PageAction> {
        val app = words.app(wallet)
        val byHand = action(text(R.string.add_address_by_hand), app?.whole != true) { follow.ask(wallet) }
        if (app == null) return listOf(byHand)
        val through = action(words.label(app), app.whole) { owners.ask(wallet) { connection.open(app, it) } }
            .takeIf { app.opens }
        val code = action(text(R.string.connect_by_qr), app.whole && !app.opens) {
            owners.ask(wallet) { connection.showCode(app, it) }
        }.takeIf { app.protocol.remote }
        return if (app.whole) listOfNotNull(through, code, byHand) else listOfNotNull(byHand, through, code)
    }

    /** That the answer of the wallet's app is waited for; null when it is not. */
    fun status(wallet: Wallet): String? =
        connection.waiting?.takeIf { it.wallet == wallet }?.let { text(R.string.waiting_for_wallet, words.named(it)) }

    /** What the button that adds an address to [wallet] does: asks which way when there are several. */
    fun add(wallet: ConnectedWallet) {
        val app = words.app(wallet.wallet)
        val byHand = follow.action(wallet.id, wallet.wallet)
        if (app == null) return byHand()
        val ask = if (app.opens) connection::open else connection::showCode
        val through = if (app.opens) text(R.string.add_through_app, words.named(app)) else text(R.string.connect_by_qr)
        host.question().setTitle(text(R.string.add_address_how))
            .setItems(arrayOf(through, text(R.string.add_address_by_hand))) { _, index ->
                if (index == 0) ask(app, wallet.id) else byHand()
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun action(title: String, main: Boolean, tap: () -> Unit) =
        PageAction(ButtonLabel(title, null), host.buttonLook(main), true) { tap() }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
