package com.coinfolio.portfolio

import android.app.Application
import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.QuoteSources
import java.io.IOException

/**
 * Screen tests run the real MainActivity, which refreshes prices on start. They must not reach
 * CoinGecko or the exchanges: an answer from the network would replace the fixture's prices
 * mid-test. Here every source fails at once, as with no connection.
 */
object OfflineQuotes : QuoteSources {
    override fun markets(ids: Set<String>): CoinGeckoClient.MarketSnapshot = throw IOException("offline")
    override fun exchangePrices(ids: Set<String>): Map<String, Double> = emptyMap()
    override fun fiatRates(): Map<String, Double> = throw IOException("offline")

    /** Call before the activity is built. */
    @JvmStatic fun install(app: Application) = AppContainer.of(app).replaceQuoteSources(this)
}
