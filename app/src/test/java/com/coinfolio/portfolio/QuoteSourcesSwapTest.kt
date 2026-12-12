package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Quote sources swapped after the quotes repository already exists are used by the next
 * refresh. The emulator tests rely on this: the app may have refreshed once before a test
 * switches to a source that fails as with no connection.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QuoteSourcesSwapTest {
    private fun pricing(price: Double) = object : QuoteSources {
        override val providers = listOf(
            PriceProvider { ids -> CoinGeckoClient.MarketSnapshot(ids.associateWith { price }, emptyMap()) },
        )
        override fun fiatRates(): Map<String, Double> = throw IOException("no rates")
    }

    @After fun offline() = OfflineQuotes.install(RuntimeEnvironment.getApplication())

    @Test fun theNextRefreshUsesTheSourcesSetAfterTheRepositoryWasMade() = runBlocking {
        val container = AppContainer.of(RuntimeEnvironment.getApplication())
        container.replaceQuoteSources(pricing(1.0))
        val quotes = container.quotes
        assertEquals(1.0, quotes.fetch(setOf("bitcoin")).snapshot!!.prices["bitcoin"]!!, 0.0)
        container.replaceQuoteSources(pricing(2.0))
        assertEquals(2.0, quotes.fetch(setOf("bitcoin")).snapshot!!.prices["bitcoin"]!!, 0.0)
        container.replaceQuoteSources(OfflineQuotes)
        val failed = quotes.fetch(setOf("bitcoin"))
        assertEquals(null, failed.snapshot)
        assertEquals("offline", failed.failure)
    }
}
