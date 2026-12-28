package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.connect.Connected
import com.coinfolio.portfolio.data.wallets.connect.WalletAnswer

/**
 * What is done with what a wallet's app answered: its addresses are followed as one wallet's, whose page opens, or it
 * is said why there are none. Those followed already are told of when they are another wallet's.
 */
internal class ToldAddress(private val context: Context, private val host: WalletsHost) {
    private val repository get() = AppContainer.of(context).walletRepository

    fun take(connected: Connected) {
        val name = connected.app.wallet.shownTitle(context)
        when (val answer = connected.answer) {
            is WalletAnswer.Shown -> follow(connected, answer)
            WalletAnswer.Refused -> say(name, text(R.string.app_refused, name))
            is WalletAnswer.Failed -> say(name, text(R.string.app_failed, name))
        }
    }

    private fun follow(connected: Connected, shown: WalletAnswer.Shown) {
        val kind = connected.app.wallet
        var owner = connected.owner
        val results = shown.addresses.map { address ->
            val name = shown.names[address].orEmpty()
            repository.follow(address, name, choice(kind, owner), connected.app.protocol.tells).also {
                // The first address makes the wallet, the others join it.
                if (it is WalletBook.Follow.Followed) owner = it.address.owner
            }
        }
        val added = results.filterIsInstance<WalletBook.Follow.Followed>().firstOrNull()?.address?.owner
        val known = results.filterIsInstance<WalletBook.Follow.AlreadyFollowed>().map { it.address.owner }
        (added ?: known.firstOrNull())?.let(host::openWallet)
        when {
            WalletBook.Follow.TooMany in results -> tooMany(kind)
            known.any { it != added } -> already(kind, known.first { it != added })
            added == null -> say(kind.shownTitle(context), text(R.string.app_failed, kind.shownTitle(context)))
        }
    }

    private fun tooMany(kind: Wallet) {
        val most = WalletBook.MAX_ADDRESSES
        say(kind.shownTitle(context), Texts.plural(context, R.plurals.too_many_addresses, most, most))
    }

    private fun already(kind: Wallet, owner: String) {
        val state = repository.state.value
        val wallet = state.wallets.first { it.id == owner }
        say(kind.shownTitle(context), text(R.string.already_followed, state.title(context, wallet)))
    }

    /** The connected wallet [owner], if it is connected still; a new one of [kind] if not. */
    private fun choice(kind: Wallet, owner: String?): WalletChoice {
        val wallets = repository.state.value.wallets
        return if (wallets.any { it.id == owner }) WalletChoice.Connected(owner!!) else WalletChoice.New(kind)
    }

    private fun say(title: String, message: String) {
        host.question().setTitle(title).setMessage(message).setPositiveButton(text(R.string.understood), null).show()
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
