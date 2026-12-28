package com.coinfolio.portfolio

import android.app.Application
import com.coinfolio.portfolio.data.DayPriceSearch
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.unlocks.UnlockSources
import java.io.IOException
import kotlinx.coroutines.Dispatchers

/**
 * Screen tests run the real MainActivity, which refreshes prices on start. They must not reach
 * CoinGecko or the exchanges: an answer from the network would replace the fixture's prices
 * mid-test. Here every source fails at once, as with no connection; so does the lookup of a coin's
 * price of a day, which the swap form asks for. The calendar of unlocks is empty, so that no page
 * depends on what is released next after the day the test runs on.
 */
object OfflineQuotes : QuoteSources {
    override val providers = listOf(PriceProvider { throw IOException("offline") })
    override fun fiatRates(): Map<String, Double> = throw IOException("offline")

    /** Call before the activity is built. */
    @JvmStatic fun install(app: Application) {
        AppContainer.of(app).replaceQuoteSources(this)
        AppContainer.of(app).replaceDayPrices(DayPriceSearch({ _, _ -> throw IOException("offline") }))
        AppContainer.of(app).replaceUnlocks(NoUnlocks, Dispatchers.IO, System::currentTimeMillis)
    }

    private object NoUnlocks : UnlockSources {
        override fun own(): String = throw IOException("no calendar")
        override fun site(): String = throw IOException("offline")
        override fun market(ids: Set<String>) = null
    }
}
