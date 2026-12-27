package com.coinfolio.portfolio.ui.asset

import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.HeldRecords
import com.coinfolio.portfolio.domain.Portfolio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A coin's ledger with the records worked out of the exchanges' histories among the user's own: an ether written
 * down by hand, half an ether Bybit's history tells a trade of, two the app first saw on Bybit (its estimate), and
 * one that left OKX with no trade (its estimate too).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AssetLedgerHeldTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val symbols = Symbols { it }

    private val own = Portfolio.Purchase("own", "ethereum", 1.0, 2_000.0, "2026-01-10", 2_000.0)
    private val traded = Portfolio.Purchase("trade", "ethereum", 0.5, 3_000.0, "2026-02-01", 1_500.0)
    private val seen = Portfolio.Purchase("seen", "ethereum", 2.0, 3_000.0, "2026-03-05", 6_000.0)
    private val left = Portfolio.BalanceOperation.sale("left", "ethereum", 1.0, 3_100.0, 3_100.0, "2026-04-01", "")
    private val bitcoin = Portfolio.Purchase("coin", "bitcoin", 0.1, 60_000.0, "2026-03-05", 6_000.0)

    @Before fun russian() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    @After fun backInRussian() = AppLanguage.use(false)

    private fun held(purchases: List<Portfolio.Purchase>, operations: List<Portfolio.BalanceOperation>,
                     estimated: Set<String>): HeldRecords {
        val sources = purchases.associate { it.id to Exchanges.BYBIT } + operations.associate { it.id to Exchanges.OKX }
        return HeldRecords(purchases, operations, estimated, sources = sources)
    }

    /** «Операции» of ether, with [held] among the user's own purchase. */
    private fun operations(held: HeldRecords): AssetUiState {
        val buys = listOf(own) + held.purchases
        val model = AssetViewModel(SavedStateHandle())
        model.tab = AssetTab.OPERATIONS
        val holding = Portfolio.holdings(buys, held.operations).first { it.coin == "ethereum" }
        model.show("ethereum", holding, 3_140.0, holding.quantity * 3_140, buys, held.operations, symbols, false, true,
            held = held)
        return model.state.value
    }

    private fun AssetUiState.line(key: String) = ledger.single { it.key == key }

    @Test fun aRecordOfAnExchangeSaysItAndIsNotOpened() {
        val state = operations(held(listOf(traded, seen), listOf(left), setOf("seen", "left")))

        assertEquals(listOf("o:left", "p:seen", "p:trade", "p:own"), state.ledger.map { it.key })
        val trade = state.line("p:trade")
        assertNull("Nothing to change or delete", trade.purchase)
        assertFalse(trade.opens)
        assertEquals("Bybit", trade.mark!!.said(app))
        assertEquals("Покупка 01-02-2026. +0,5. Bybit", trade.description(app))
        val sold = state.line("o:left")
        assertNull(sold.operation)
        assertFalse(sold.opens)
    }

    @Test fun anEstimateIsMarkedAsOne() {
        val state = operations(held(listOf(traded, seen), listOf(left), setOf("seen", "left")))

        assertEquals("Bybit · оценка", state.line("p:seen").mark!!.said(app))
        assertEquals("Покупка 05-03-2026. +2. Bybit · оценка", state.line("p:seen").description(app))
        assertEquals("OKX · оценка", state.line("o:left").mark!!.said(app))
        assertEquals(R.string.ledger_estimate_note, state.note)
    }

    @Test fun theUsersOwnRecordStaysTheirsToChange() {
        val state = operations(held(listOf(traded, seen), listOf(left), setOf("seen", "left")))

        val line = state.line("p:own")
        assertSame(own, line.purchase)
        assertTrue(line.opens)
        assertNull(line.mark)
        assertEquals("Покупка 10-01-2026. +1. Изменить или удалить", line.description(app))
    }

    /** No estimate among the coin's records: the note says where the lines are from, and nothing of estimates. */
    @Test fun withoutAnEstimateTheNoteSaysOnlyWhereTheLinesAreFrom() {
        val state = operations(held(listOf(traded, bitcoin), emptyList(), setOf("coin")))

        assertEquals("An estimate of bitcoin is no estimate of ether", R.string.ledger_held_note, state.note)
        assertEquals("Bybit", state.line("p:trade").mark!!.said(app))
    }

    @Test fun aLedgerOfTheUsersOwnSaysNothingOfExchanges() {
        val state = operations(held(listOf(bitcoin), emptyList(), setOf("coin")))

        assertEquals(listOf("p:own"), state.ledger.map { it.key })
        assertNull(state.note)
    }

    @Test fun inEnglishTheMarkIsSaidInEnglish() {
        AppLanguage.use(true)

        val state = operations(held(listOf(seen), emptyList(), setOf("seen")))

        assertEquals("Bybit · estimate", state.line("p:seen").mark!!.said(app))
    }
}
