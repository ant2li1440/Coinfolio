package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.CoinOfTicker
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.wallets.WalletsLook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** The app as «Стейкинг» and «История наград» see it, with a portfolio of a few coins; notes what they open. */
internal class TestStakingHost(private val kit: () -> ViewKit, private val forms: OwnStakeForm? = null) : StakingHost {
    var hidden = false
    var ready = true
    var redraws = 0
    var holds = mapOf("ethereum" to 3.0, "solana" to 12.0)
    val opened = mutableListOf<String>()

    override fun amountsHidden() = hidden
    override fun ledgerReady() = ready
    override fun book(): String? = null
    override fun look() = kit().let { kit ->
        WalletsLook(
            ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative),
            KitColors.from(kit.palette), kit.motion(),
        )
    }

    override fun coins() = CoinOfTicker { mapOf("BNB" to "binancecoin", "USDT" to "tether", "ETH" to "ethereum")[it] }
    override fun openAsset(coin: String) {
        opened += coin
    }

    override fun price(coin: String) = mapOf("ethereum" to 3400.0, "solana" to 150.0)[coin]
    override fun held() = holds
    override fun ownStakes() = forms!!
    override fun open(section: String) {
        opened += section
    }

    override fun scope() = CoroutineScope(Dispatchers.Unconfined)
    override fun redraw() {
        redraws++
    }
}
