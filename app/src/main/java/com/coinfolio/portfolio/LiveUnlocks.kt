package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.unlocks.UnlockBook
import com.coinfolio.portfolio.data.unlocks.UnlockSources
import com.coinfolio.portfolio.data.wallets.HttpWalletTransport

/** The base of unlocks in the app and on Coinfolio's site, with the figures of the app's own price sources. */
internal class LiveUnlocks(private val context: Context, private val quotes: () -> QuoteSources) : UnlockSources {
    private val web = HttpWalletTransport(maxBytes = UnlockBook.MOST_BYTES)

    override fun own(): String = context.assets.open("unlocks.json").bufferedReader().use { it.readText() }

    override fun site(): String = web.get(UnlockBook.SITE)

    override fun market(ids: Set<String>): CoinGeckoClient.MarketSnapshot? =
        PriceChain.ask(quotes().providers, ids).snapshot
}
