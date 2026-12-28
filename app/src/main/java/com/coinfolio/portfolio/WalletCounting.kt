package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.StringRes
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletCoin
import com.coinfolio.portfolio.data.wallets.WalletPlace
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.data.wallets.count
import com.coinfolio.portfolio.data.wallets.counted
import com.coinfolio.portfolio.data.wallets.leave
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.wallets.WalletPlaceLook
import kotlinx.coroutines.isActive

/**
 * A connected wallet and the portfolios: what its page and its rows say of the one it is counted in, and the buttons
 * that add it to the open portfolio, move it to another or count it in none. Nothing is counted before the owner says
 * so, nor what was paid for the coins, which is not known. A coin the portfolio's records hold already is asked about:
 * the same coins would be counted twice.
 */
internal class WalletCounting(
    private val context: Context,
    private val host: WalletsHost,
    private val blocks: WalletBlocks,
) {
    private val portfolio: OpenPortfolio get() = host.portfolio()

    /** What a row of [wallet] says after when it was read: where it is counted; null for the open portfolio. */
    fun note(wallet: ConnectedWallet): String? = when (val place = wallet.place) {
        null -> text(R.string.wallet_in_none)
        WalletPlace(portfolio.id) -> null
        else -> portfolio.name(place.book)?.let { text(R.string.exchange_of_book, it) }
            ?: text(R.string.exchange_of_another_book)
    }

    /** What the page of [wallet] says of its portfolio, and the buttons under it. */
    fun place(state: WalletsState, wallet: ConnectedWallet): WalletPlaceLook {
        val place = wallet.place
        val open = portfolio.title
        val read = state.holdings(wallet.id).readAt != null
        return when {
            place == null -> WalletPlaceLook(
                text(R.string.wallet_not_counted),
                listOf(button(text(R.string.add_wallet_to_book, open), read, true) { add(wallet) }),
                text(R.string.wallet_adding_means),
            )
            place.book == portfolio.id -> WalletPlaceLook(
                text(R.string.exchange_in_book, open) + part(state, wallet),
                listOfNotNull(
                    button(text(R.string.move_exchange)) { move(wallet) }.takeIf { portfolio.others().isNotEmpty() },
                    button(text(R.string.stop_counting)) { change { it.count(wallet.id, null) } },
                ),
                text(R.string.wallet_counted_means),
            )
            else -> WalletPlaceLook(
                elsewhere(place, open),
                listOf(
                    button(text(R.string.count_exchange_here, open), read) { add(wallet) },
                    button(text(R.string.stop_counting)) { change { it.count(wallet.id, null) } },
                ),
                null,
            )
        }
    }

    /** Counts the coin [coin] of [wallet] with it, or leaves it out. */
    fun choose(wallet: ConnectedWallet, coin: WalletCoin, counted: Boolean) =
        change { it.leave(wallet.id, coin.key, !counted) }

    private fun elsewhere(place: WalletPlace, open: String): String = portfolio.name(place.book)
        ?.let { text(R.string.wallet_counted_elsewhere, it, open) }
        ?: text(R.string.wallet_counted_in_another, open)

    /** With coins of [wallet] left out: how much of it the portfolio counts. */
    private fun part(state: WalletsState, wallet: ConnectedWallet): String {
        val counted = state.counted(wallet)
        if (counted.coins.size == state.holdings(wallet.id).coins.size) return ""
        return blocks.total(counted, state.prices)?.let { " " + text(R.string.wallet_counted_part, it) }.orEmpty()
    }

    /**
     * Counts [wallet] in the open portfolio. When the portfolio's records hold some of its coins, asks first whether
     * these are the same coins: then they are left out of the wallet, and stay counted once, by the records.
     */
    private fun add(wallet: ConnectedWallet) {
        if (!portfolio.ready()) return
        val here = WalletPlace(portfolio.id)
        val recorded = portfolio.recorded()
        val state = AppContainer.of(context).walletRepository.state.value
        val both = state.counted(wallet).coins.filter { it.coin.priceId in recorded }
        if (both.isEmpty()) {
            change { it.count(wallet.id, here) }
            return
        }
        val tickers = both.map { it.coin.ticker }.distinct().joinToString(", ")
        val choices = arrayOf(text(R.string.same_coins), text(R.string.other_coins))
        val session = host.sessionScope()
        host.question().setTitle(text(R.string.coins_recorded_title, tickers))
            .setItems(choices) { _, index ->
                val without = if (index == 0) both.map { it.key } else emptyList()
                if (session.isActive) change { it.count(wallet.id, here, without) }
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    /** Lists the account's other portfolios; [wallet] is counted in the one chosen from then on. */
    private fun move(wallet: ConnectedWallet) {
        val others = portfolio.others()
        val session = host.sessionScope()
        val state = AppContainer.of(context).walletRepository.state.value
        host.question().setTitle(text(R.string.move_exchange_title, state.title(context, wallet)))
            .setItems(others.map { portfolio.name(it).orEmpty() }.toTypedArray()) { _, index ->
                if (session.isActive) change { it.count(wallet.id, WalletPlace(others[index])) }
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun change(change: (WalletBook) -> Unit) {
        AppContainer.of(context).walletRepository.change(change)
        host.redraw()
    }

    private fun button(title: String, usable: Boolean = true, main: Boolean = false, tap: () -> Unit) =
        PageAction(ButtonLabel(title, null), host.buttonLook(main), usable) { tap() }

    private fun text(@StringRes id: Int, vararg args: Any): String = Texts.get(context, id, *args)
}
