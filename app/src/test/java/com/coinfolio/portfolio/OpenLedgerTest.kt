package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The open portfolio keeps its worked-out figures until its records or prices change. */
class OpenLedgerTest {
    private val quotes = mutableMapOf("bitcoin" to 50000.0)
    private val ledger = OpenLedger(object : OpenLedger.Host {
        override fun quotes(): Map<String, Double> = quotes
        override fun ranks(): Map<String, Int> = emptyMap()
        override fun quantity(n: Double) = n.toString()
        override fun text(id: Int, vararg args: Any) = "text $id"
    })

    init {
        ledger.purchases += Portfolio.Purchase("p1", "bitcoin", 0.5, 40000.0, "2025-01-01")
        ledger.purchases += Portfolio.Purchase("p2", "ethereum", 2.0, 2000.0, "2025-01-02")
    }

    @Test fun figuresAreKeptUntilForgotten() {
        val first = ledger.analyticsSnapshot()
        assertSame(first, ledger.analyticsSnapshot())
        val holding = ledger.holding("bitcoin")
        ledger.forgetAnalytics()
        assertNotSame("Prices changed: the snapshot is worked out again", first, ledger.analyticsSnapshot())
        assertSame("…but the holdings are kept", holding, ledger.holding("bitcoin"))
        ledger.purchases += Portfolio.Purchase("p3", "bitcoin", 0.5, 60000.0, "2025-02-01")
        assertEquals("Not counted until forgotten", 0.5, ledger.holding("bitcoin")!!.quantity, 1e-12)
        ledger.forgetFigures()
        assertEquals(1.0, ledger.holding("bitcoin")!!.quantity, 1e-12)
    }

    @Test fun aValueNeedsAPrice() {
        assertEquals(25000.0, ledger.holdingValue(ledger.holding("bitcoin")!!)!!, 1e-9)
        assertNull("No price for ether", ledger.holdingValue(ledger.holding("ethereum")!!))
    }

    @Test fun aCoinAddedByHandWinsOverTheCatalog() {
        val catalog = ledger.asset("bitcoin")
        ledger.customAssets["bitcoin"] = Portfolio.Asset("bitcoin", "XBT", "Bitcoin (свой)", "₿")
        assertEquals("XBT", ledger.asset("bitcoin").symbol)
        assertEquals("XBT, ${ledger.asset("ethereum").symbol}", ledger.symbols(listOf("bitcoin", "ethereum")))
        assertEquals(catalog.id, ledger.allAssets().first().id)
    }
}
