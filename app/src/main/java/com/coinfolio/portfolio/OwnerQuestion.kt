package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.wallets.Wallet

/**
 * Whose an address about to be added is: when wallets of its kind are connected already, one of them or a new one, as
 * their owner says; with none connected there is nothing to ask.
 */
internal class OwnerQuestion(private val context: Context, private val host: WalletsHost) {
    /** Tells [then] the connected wallet of [kind] chosen, or null for a new one; nothing when it is not chosen. */
    fun ask(kind: Wallet, then: (String?) -> Unit) {
        val state = AppContainer.of(context).walletRepository.state.value
        val connected = state.wallets.filter { it.wallet == kind }
        if (connected.isEmpty()) return then(null)
        val titles = connected.map { state.title(context, it) } + Texts.get(context, R.string.new_wallet)
        host.question().setTitle(Texts.get(context, R.string.add_address_where))
            .setItems(titles.toTypedArray()) { _, index -> then(connected.getOrNull(index)?.id) }
            .setNegativeButton(Texts.get(context, R.string.cancel), null)
            .show()
    }
}
