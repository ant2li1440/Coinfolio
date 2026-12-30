package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletGroup
import com.coinfolio.portfolio.data.wallets.connect.Protocol
import com.coinfolio.portfolio.data.wallets.connect.WalletApp

/** What the page that connects a wallet says of the way to do it: through the wallet's own app, or by hand. */
internal class ConnectionWords(private val context: Context) {
    /** The app of [wallet] that can be asked, if there is one. */
    fun app(wallet: Wallet): WalletApp? = AppContainer.of(context).walletConnector.app(wallet)

    /** What to do in turn: with the wallet's app, or, where it cannot be asked for most of it, by hand. */
    fun steps(wallet: Wallet): List<String> {
        val app = app(wallet)?.takeIf { it.whole } ?: return byHand(wallet)
        val agree = text(
            when (app.protocol) {
                Protocol.Trezor -> R.string.connect_trezor_agree
                is Protocol.WalletConnect -> R.string.connect_accounts_agree
                else -> R.string.connect_app_agree
            },
        )
        val back = if (network(app) == null) R.string.connect_accounts_back else R.string.connect_app_back
        val steps = if (app.opens) {
            listOf(text(R.string.connect_app_open, label(app)))
        } else {
            listOf(
                text(R.string.connect_code_open, text(R.string.connect_by_qr)),
                text(R.string.connect_code_take, named(app)),
            )
        }
        return steps + agree + text(back)
    }

    /** What to do in turn for the camera to read an address of [wallet] on a computer or another phone. */
    fun scanned(wallet: Wallet): List<String> {
        val name = wallet.title
        return listOfNotNull(
            if (name == null) text(R.string.scan_step_open_any) else text(R.string.scan_step_open, name),
            text(R.string.scan_step_show),
            text(R.string.scan_step_key).takeIf { wallet.group == WalletGroup.HARDWARE || name == null },
            text(R.string.scan_step_point, text(R.string.scan_address)),
        )
    }

    private fun byHand(wallet: Wallet): List<String> {
        val name = wallet.title
        return listOfNotNull(
            if (name == null) text(R.string.connect_step_open_any) else text(R.string.connect_step_open, name),
            text(R.string.connect_step_copy),
            text(R.string.connect_step_key).takeIf { wallet.group == WalletGroup.HARDWARE || name == null },
            text(R.string.connect_step_paste, text(R.string.add_address_by_hand)),
        )
    }

    /** What the app of [wallet] does not tell: other accounts and networks; null when there is no app to ask. */
    fun limit(wallet: Wallet): String? = app(wallet)?.let { app ->
        when (app.protocol) {
            Protocol.Trezor -> text(R.string.trezor_tells)
            is Protocol.WalletConnect -> text(R.string.accounts_told, named(app))
            else -> text(R.string.app_tells_one, named(app), network(app).orEmpty())
        }
    }

    /** What the button that asks [app] says. */
    fun label(app: WalletApp): String =
        network(app)?.takeIf { !app.whole }?.let { text(R.string.connect_address_of, it) }
            ?: text(R.string.connect_exchange, named(app))

    /** [app] by the name of its wallet. */
    fun named(app: WalletApp): String = app.wallet.shownTitle(context)

    /** The network whose address [app] tells, by its own name; null when it tells of several. */
    private fun network(app: WalletApp): String? = when (app.protocol) {
        Protocol.Phantom -> "Solana"
        Protocol.Trezor, is Protocol.WalletConnect -> null
        is Protocol.Ton -> "TON"
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
