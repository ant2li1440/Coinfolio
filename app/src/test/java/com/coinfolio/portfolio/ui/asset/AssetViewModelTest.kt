package com.coinfolio.portfolio.ui.asset

import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.domain.Portfolio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The coin page's figures and ledger, computed without the activity. */
class AssetViewModelTest {
    private val nb = " "
    private val symbols = Symbols { coin -> mapOf("bitcoin" to "BTC", "ethereum" to "ETH")[coin] ?: coin }

    @Before fun russian() {
        I18n.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    private fun buy(id: String, coin: String, quantity: Double, price: Double, date: String, invested: Double) =
        Portfolio.Purchase(id, coin, quantity, price, date, invested)

    private fun model(saved: SavedStateHandle = SavedStateHandle()) = AssetViewModel(saved)

    /** Shows ETH bought at $2 800 with [operations], priced at $3 140. */
    private fun ethereum(vararg operations: Portfolio.BalanceOperation, hidden: Boolean = false,
                         model: AssetViewModel = model()): AssetUiState {
        val buys = listOf(buy("rounded", "ethereum", .25, 2800.0, "2026-11-01", 700.0008))
        val ops = operations.toList()
        val h = Portfolio.holdings(buys, ops).single()
        val value = if (h.quantity == 0.0) 0.0 else h.quantity * 3140
        model.show("ethereum", h, 3140.0, value, buys, ops, symbols, hidden, true)
        return model.state.value
    }

    private fun AssetUiState.figure(label: String): Figure? =
        statement.flatMap { listOf(it.first, it.second) }.firstOrNull { it.label == label }

    @Test fun equalBreakEvenIsNotRepeated() {
        val s = ethereum()
        assertEquals(AssetTab.OVERVIEW, s.tab)
        assertEquals("0,25", s.figure("Количество")!!.value)
        assertEquals("$3${nb}140,00", s.figure("Текущая цена")!!.value)
        assertEquals("$700,00", s.figure("Вложено")!!.value)
        assertEquals("$2${nb}800,00", s.figure("Средняя цена покупки")!!.value)
        assertNull(s.figure("Безубыточность"))
        // 0.25 · 3 140 − 700.0008 = 84.9992; no sales yet, so the cell is profit / loss.
        assertEquals(Formats.signedMoney(84.9992), s.figure("Прибыль / убыток")!!.value)
        assertEquals(Tone.POSITIVE, s.figure("Прибыль / убыток")!!.tone)
        assertEquals(Formats.signedPercent(84.9992 / 700.0008 * 100), s.figure("Доходность")!!.value)
        assertNull(s.warning)
        assertNull(s.note)
    }

    @Test fun breakEvenAppearsWhenFeesMoveItTenPercent() {
        // 0.225 ETH left from $700: break-even 3 111.11 against an average buy of 2 800.
        val s = ethereum(Portfolio.BalanceOperation("adjust", "ethereum", "adjustment", -.025, "2026-11-01", ""))
        assertEquals("$2${nb}800,00", s.figure("Средняя цена покупки")!!.value)
        assertEquals("$3${nb}111,11", s.figure("Безубыточность")!!.value)
        assertEquals("Прибыль / убыток", s.statement[2].second.label)
    }

    @Test fun nothingLeftHasNoBreakEven() {
        val s = ethereum(Portfolio.BalanceOperation("adjust", "ethereum", "adjustment", -.25, "2026-11-01", ""))
        assertEquals("$2${nb}800,00", s.figure("Средняя цена покупки")!!.value)
        assertNull(s.figure("Безубыточность"))
    }

    @Test fun salesShowRealizedResult() {
        val sale = Portfolio.BalanceOperation.sale("s1", "ethereum", .05, 3400.0, 170.0, "2026-11-20", "")
        val s = ethereum(sale)
        // Sold 0.05 bought at 2 800.0032 for 170: realized ≈ +30.
        val realized = s.figure("Реализовано продажами")!!
        assertEquals(Tone.POSITIVE, realized.tone)
        assertEquals("Прибыль / убыток", s.statement[2].second.label)
    }

    @Test fun negativeBalanceWarns() {
        val s = ethereum(Portfolio.BalanceOperation("fee", "ethereum", "fee", -.5, "2026-11-02", ""))
        assertEquals("Отрицательный остаток. Проверьте операции.", s.warning)
    }

    @Test fun hiddenBalancesHideEveryFigureAndItsColour() {
        val s = ethereum(hidden = true)
        for ((a, b) in s.statement) for (f in listOf(a, b)) {
            assertEquals(f.label, "••••", f.value)
            assertEquals(f.label, true, f.tone == Tone.TEXT || f.tone == Tone.MUTED)
        }
    }

    @Test fun coinWithoutPurchasesExplainsItself() {
        val m = model()
        m.show("solana", null, 152.0, null, emptyList(), emptyList(), symbols, false, false)
        assertEquals("Загружаем портфель…", m.state.value.note)
        m.show("solana", null, 152.0, null, emptyList(), emptyList(), symbols, false, true)
        assertEquals("Актив без покупок", m.state.value.note)
        assertEquals(emptyList<Pair<Figure, Figure>>(), m.state.value.statement)
        m.tab = AssetTab.OPERATIONS
        assertEquals("Операций по этой монете пока нет.", m.state.value.note)
    }

    @Test fun operationsTabListsTheLedgerNewestFirst() {
        val buys = listOf(
            buy("b1", "ethereum", 1.0, 2000.0, "2026-01-10", 2010.0),
            buy("swap_7", "ethereum", .5, 3000.0, "2026-03-01", 1500.0),
            buy("b2", "bitcoin", .1, 60000.0, "2026-02-01", 6000.0),
        )
        val ops = listOf(
            Portfolio.BalanceOperation.sale("swap_7", "bitcoin", .025, 60000.0, 1500.0, "2026-03-01", "в ETH"),
            Portfolio.BalanceOperation("f1", "ethereum", "fee", -.01, "2026-02-15", ""),
        )
        val m = model()
        m.tab = AssetTab.OPERATIONS
        val h = Portfolio.holdings(buys, ops).first { it.coin == "ethereum" }
        m.show("ethereum", h, 3140.0, h.quantity * 3140, buys, ops, symbols, false, true)
        val s = m.state.value
        assertEquals(listOf("p:swap_7", "o:f1", "p:b1"), s.ledger.map { it.key })
        assertEquals("Обмен", s.ledger[0].title)
        assertEquals("01-03-2026", s.ledger[0].date)
        assertEquals("+0,5", s.ledger[0].amount)
        assertEquals("из BTC · сделка $1${nb}500,00", s.ledger[0].detail)
        assertEquals("Комиссия", s.ledger[1].title)
        assertEquals("−0,01", s.ledger[1].amount)
        assertEquals(Tone.MUTED, s.ledger[1].tone)
        assertEquals("по $2${nb}000,00 · вложено $2${nb}010,00", s.ledger[2].detail)
        assertEquals("Покупка 10-01-2026. +1. Изменить или удалить", s.ledger[2].description)
        assertEquals(listOf("Куплено", "Продано", "Комиссии", "Корректировки"),
            s.statement.flatMap { listOf(it.first.label, it.second.label) })
        assertEquals("1,5", s.figure("Куплено")!!.value)
        assertEquals("0,01", s.figure("Комиссии")!!.value)
        assertNull(s.note)
    }

    @Test fun tabSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        model(saved).tab = AssetTab.OPERATIONS
        assertEquals(AssetTab.OPERATIONS, model(saved).tab)
        assertEquals(AssetTab.OVERVIEW, AssetTab.of("chart"))
        assertEquals(AssetTab.OVERVIEW, model().tab)
    }
}
