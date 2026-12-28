package com.coinfolio.portfolio

import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The open portfolio keeps its worked-out figures until its records or prices change; the figures the pages show
 * count each record at the rate of its day in the display currency.
 */
class OpenLedgerTest {
    private val quotes = mutableMapOf("bitcoin" to 50000.0)
    private val tickers = mutableMapOf<String, String>()
    private val today = LocalDate.of(2025, 3, 1)
    private var display = DisplayLedger.Display("USD", null, today) { null }
    private val ledger = OpenLedger(object : OpenLedger.Host {
        override fun quotes(): Map<String, Double> = quotes
        override fun ranks(): Map<String, Int> = emptyMap()
        override fun quantity(n: Double) = n.toString()
        override fun text(id: Int, vararg args: Any) = "text $id"
        override fun display(): DisplayLedger.Display = display
        override fun heldTicker(id: String) = tickers[id]
    })

    /** [now] euros for a dollar today; 0.95 on the day of the bitcoin purchase, unknown on the ether's. */
    private fun euros(now: Double) {
        display = DisplayLedger.Display("EUR", now, today) { day -> 0.95.takeIf { day == LocalDate.of(2025, 1, 1) } }
    }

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

    /** A coin only a connected wallet holds is named by its ticker there; the app's own names come first. */
    @Test fun aCoinOnlyAWalletHoldsIsNamedByItsTicker() {
        assertEquals("ONDO-FINANCE", ledger.asset("ondo-finance").symbol)
        tickers["ondo-finance"] = "ONDO"
        tickers["bitcoin"] = "WRONG"
        val coin = ledger.asset("ondo-finance")
        assertEquals(listOf("ondo-finance", "ONDO", "ONDO", "O"), listOf(coin.id, coin.symbol, coin.name, coin.glyph))
        assertEquals("BTC", ledger.asset("bitcoin").symbol)
        ledger.customAssets["ondo-finance"] = Portfolio.Asset("ondo-finance", "ONDO", "Ondo", "◈")
        assertEquals("Ondo", ledger.asset("ondo-finance").name)
    }

    @Test fun aCoinAddedByHandWinsOverTheCatalog() {
        val catalog = ledger.asset("bitcoin")
        ledger.customAssets["bitcoin"] = Portfolio.Asset("bitcoin", "XBT", "Bitcoin (свой)", "₿")
        assertEquals("XBT", ledger.asset("bitcoin").symbol)
        assertEquals("XBT, ${ledger.asset("ethereum").symbol}", ledger.symbols(listOf("bitcoin", "ethereum")))
        assertEquals(catalog.id, ledger.allAssets().first().id)
    }

    @Test fun inDollarsThePagesShowTheStoredFigures() {
        assertSame(ledger.purchases, ledger.shownLedger().purchases)
        assertSame(ledger.balanceOperations, ledger.shownLedger().operations)
        assertSame(ledger.analyticsSnapshot(), ledger.shownSnapshot())
        assertSame(ledger.holding("bitcoin"), ledger.shownHolding("bitcoin"))
        assertEquals(0, ledger.shownAtTodaysRate())
        euros(0.9)
        display = DisplayLedger.Display("EUR", null, today) { 0.95 }
        ledger.forgetShown()
        assertSame("without today's rate the pages show dollars", ledger.analyticsSnapshot(), ledger.shownSnapshot())
    }

    @Test fun inEurosEachPurchaseCountsAtTheRateOfItsDay() {
        euros(0.9)
        // 20 000 dollars on 1 January were 19 000 euros: at today's 0.9 that is 19 000 / 0.9 dollars on the pages.
        val bitcoin = ledger.shownHolding("bitcoin")!!
        assertEquals(19000 / 0.9, bitcoin.cost, 1e-6)
        assertEquals("stored in dollars", 20000.0, ledger.holding("bitcoin")!!.cost, 1e-9)
        assertEquals("the ether's day is not known: today's rate", 4000.0, ledger.shownHolding("ethereum")!!.cost, 1e-9)
        assertEquals(1, ledger.shownLedger().atTodaysRate)
        assertEquals(1, ledger.shownAtTodaysRate())
        assertNull(ledger.shownHolding("dogecoin"))
        val shown = ledger.shownSnapshot()
        assertEquals(19000 / 0.9 + 4000, shown.invested, 1e-6)
        assertEquals(24000.0, ledger.analyticsSnapshot().invested, 1e-9)
        val values = ledger.analyticsSnapshot().rows.map { it.value }
        assertEquals("worth the same now", values, shown.rows.map { it.value })
    }

    @Test fun shownFiguresAreKeptUntilForgotten() {
        euros(0.9)
        val first = ledger.shownSnapshot()
        assertSame(first, ledger.shownSnapshot())
        val holding = ledger.shownHolding("bitcoin")
        ledger.forgetAnalytics()
        val second = ledger.shownSnapshot()
        assertNotSame("Prices changed: the snapshot is worked out again", first, second)
        assertSame("…but the holdings are kept", holding, ledger.shownHolding("bitcoin"))
        euros(0.8)
        assertSame("Not counted again until forgotten", second, ledger.shownSnapshot())
        ledger.forgetShown()
        assertEquals(19000 / 0.8, ledger.shownHolding("bitcoin")!!.cost, 1e-6)
        assertNotEquals(second.invested, ledger.shownSnapshot().invested, 1e-6)
        ledger.purchases += Portfolio.Purchase("p3", "bitcoin", 0.5, 60000.0, "2025-02-01")
        assertEquals("Not counted until forgotten", 0.5, ledger.shownHolding("bitcoin")!!.quantity, 1e-12)
        ledger.forgetFigures()
        assertEquals(1.0, ledger.shownHolding("bitcoin")!!.quantity, 1e-12)
        display = DisplayLedger.Display("USD", 1.0, today) { null }
        ledger.forgetShown()
        assertSame("back in dollars", ledger.analyticsSnapshot(), ledger.shownSnapshot())
    }
}
