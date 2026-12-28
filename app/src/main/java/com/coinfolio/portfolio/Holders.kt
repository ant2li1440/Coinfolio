package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.ui.kit.KitBrand
import com.coinfolio.portfolio.ui.nav.PageRoute

/**
 * Who holds the balances of the list of assets (ExchangeBalance.exchange): an exchange, told by its id, or a wallet
 * connected on this phone ([ConnectedWallet.holder]). What the pages call it, its sign, the page it has and when it
 * was last read.
 */
internal object Holders {
    @JvmStatic fun title(c: Context, holder: String): String {
        if (!isWallet(holder)) return Exchanges.title(holder)
        val state = state(c)
        return wallet(state, holder)?.let { state.title(c, it) } ?: Wallet.OTHER.shownTitle(c)
    }

    @JvmStatic fun brand(c: Context, holder: String): KitBrand {
        if (!isWallet(holder)) return BrandLogos.exchange(holder)
        val kind = wallet(state(c), holder)?.wallet ?: Wallet.OTHER
        return BrandLogos.wallet(kind, kind.shownTitle(c))
    }

    /** The section that is the page of [holder]. */
    @JvmStatic fun page(holder: String): String = if (isWallet(holder)) {
        PageRoute.wallet(holder.removePrefix(ConnectedWallet.HOLDER))
    } else {
        PageRoute.exchange(holder)
    }

    /** When [holder] was read last; null when it was not yet. */
    @JvmStatic fun readAt(c: Context, holder: String): Long? {
        if (!isWallet(holder)) return Exchanges.last(c, holder)?.at
        val state = state(c)
        return wallet(state, holder)?.let { state.holdings(it.id).readAt }
    }

    /** What a tap on [holder] does, as a screen reader says it: «Открыть биржу» or «Открыть кошелёк». */
    @JvmStatic fun opens(c: Context, holder: String): String =
        Texts.get(c, if (isWallet(holder)) R.string.open_wallet_said else R.string.open_exchange_said)

    /** Where what [holders] hold lies: «на биржах», «в кошельках» or «на биржах и в кошельках». */
    @JvmStatic fun where(c: Context, holders: Collection<String>): String = Texts.get(
        c,
        when {
            holders.none { isWallet(it) } -> R.string.where_exchanges
            holders.all { isWallet(it) } -> R.string.where_wallets
            else -> R.string.where_both
        },
    )

    private fun isWallet(holder: String) = holder.startsWith(ConnectedWallet.HOLDER)

    private fun state(c: Context): WalletsState = AppContainer.of(c).walletRepository.state.value

    private fun wallet(state: WalletsState, holder: String) = state.wallets.firstOrNull { it.holder == holder }
}
