package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.CoinGeckoClient
import com.coinfolio.portfolio.data.PriceProvider
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.unlocks.UnlockBaseText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The schedules come with the app, and their figures from the app's own sources of prices. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LiveUnlocksTest {
    private val asked = mutableListOf<Set<String>>()
    private val quotes = object : QuoteSources {
        override val providers = listOf(
            PriceProvider { ids ->
                asked += ids
                val none = emptyMap<String, Int>()
                val supplies = mapOf("arbitrum" to 5.8e9)
                CoinGeckoClient.MarketSnapshot(
                    mapOf("arbitrum" to 0.4), none, emptyMap(), emptyMap(), emptyMap(), supplies,
                )
            },
        )

        override fun fiatRates(): Map<String, Double> = emptyMap()
    }
    private val live = LiveUnlocks(RuntimeEnvironment.getApplication()) { quotes }

    @Test fun theBaseComesWithTheApp() {
        val base = UnlockBaseText.read(live.own())
        assertTrue(base != null && base.coins.any { it.id == "arbitrum" })
    }

    @Test fun theFiguresComeFromTheAppsSources() {
        val told = live.market(setOf("arbitrum"))
        assertEquals(listOf(setOf("arbitrum")), asked)
        assertEquals(mapOf("arbitrum" to 0.4), told?.prices)
        assertEquals(mapOf("arbitrum" to 5.8e9), told?.supplies)
    }
}
