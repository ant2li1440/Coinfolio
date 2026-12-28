package com.coinfolio.portfolio.ui.asset

import androidx.lifecycle.SavedStateHandle
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Formats
import com.coinfolio.portfolio.Texts
import com.coinfolio.portfolio.domain.Deal
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.UiText
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The coin page's figures and ledger, computed without the activity; their texts said as the screen says them (in the
 * app's language).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AssetViewModelTest {
    private val nb = " "
    private val symbols = Symbols { coin -> mapOf("bitcoin" to "BTC", "ethereum" to "ETH")[coin] ?: coin }

    @Before fun russian() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rounded = false
    }

    @After fun backInRussian() = AppLanguage.use(false)

    private val app get() = RuntimeEnvironment.getApplication()

    /** The app's text [id] as the screen says it; null for none. */
    private fun said(id: Int?): String? = id?.let { Texts.get(app, it) }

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
        statement.flatMap { listOf(it.first, it.second) }.firstOrNull { said(it.label) == label }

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
        assertEquals("Прибыль / убыток", said(s.statement[2].second.label))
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
        assertEquals("Прибыль / убыток", said(s.statement[2].second.label))
    }

    @Test fun negativeBalanceWarns() {
        val s = ethereum(Portfolio.BalanceOperation("fee", "ethereum", "fee", -.5, "2026-11-02", ""))
        assertEquals("Отрицательный остаток. Проверьте операции.", said(s.warning))
    }

    /** The eye set to leave the percents («Внешний вид», «Глаз») leaves them and their colour, and no amount. */
    @Test fun percentsLeftByTheEyeStayWithTheirColour() {
        fun figures(hidden: Boolean): List<Figure> {
            val m = model()
            val buys = listOf(buy("p1", "ethereum", 2.0, 2_500.0, "2026-11-01", 5_000.0))
            val h = Portfolio.holdings(buys, emptyList()).single()
            m.show("ethereum", h, 3140.0, 6_280.0, buys, emptyList(), symbols, hidden, true, percentsHidden = false)
            return m.state.value.statement.flatMap { listOfNotNull(it.first, it.second) }
        }
        val open = figures(hidden = false)
        val left = figures(hidden = true)
        assertTrue("A percent is among them", open.any { it.value.endsWith("%") })
        assertEquals(open.map { it.tone }, left.map { it.tone })
        assertEquals(open.map { if (it.value.endsWith("%")) it.value else "••••" }, left.map { it.value })
    }

    @Test fun hiddenBalancesHideEveryFigureAndItsColour() {
        val s = ethereum(hidden = true)
        for ((a, b) in s.statement) for (f in listOf(a, b)) {
            assertEquals(said(f.label), "••••", f.value)
            assertEquals(said(f.label), true, f.tone == Tone.TEXT || f.tone == Tone.MUTED)
        }
    }

    @Test fun coinWithoutPurchasesExplainsItself() {
        val m = model()
        m.show("solana", null, 152.0, null, emptyList(), emptyList(), symbols, false, false)
        assertEquals("Загружаем портфель…", said(m.state.value.note))
        m.show("solana", null, 152.0, null, emptyList(), emptyList(), symbols, false, true)
        assertEquals("Актив без покупок", said(m.state.value.note))
        assertEquals(emptyList<Pair<Figure, Figure>>(), m.state.value.statement)
        m.tab = AssetTab.OPERATIONS
        assertEquals("Операций по этой монете пока нет.", said(m.state.value.note))
    }

    /** A ledger of Ethereum: a purchase, a swap from Bitcoin and a fee, shown on the operations tab. */
    private fun ledger(): AssetUiState {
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
        return m.state.value
    }

    @Test fun operationsTabListsTheLedgerNewestFirst() {
        val s = ledger()
        assertEquals(listOf("p:swap_7", "o:f1", "p:b1"), s.ledger.map { it.key })
        assertEquals("Обмен", said(s.ledger[0].title))
        assertEquals("01-03-2026", s.ledger[0].date)
        assertEquals("+0,5", s.ledger[0].amount)
        assertEquals("из BTC · сделка $1${nb}500,00", s.ledger[0].detail.said(app))
        assertEquals("Комиссия", said(s.ledger[1].title))
        assertEquals("−0,01", s.ledger[1].amount)
        assertEquals(Tone.MUTED, s.ledger[1].tone)
        assertEquals("по $2${nb}000,00 · вложено $2${nb}010,00", s.ledger[2].detail.said(app))
        assertEquals("Покупка 10-01-2026. +1. Изменить или удалить", s.ledger[2].description(app))
        assertEquals(listOf("Куплено", "Продано", "Комиссии", "Корректировки"),
            s.statement.flatMap { listOf(said(it.first.label), said(it.second.label)) })
        assertEquals("1,5", s.figure("Куплено")!!.value)
        assertEquals("0,01", s.figure("Комиссии")!!.value)
        assertNull(s.note)
    }

    /** The operations tab of [coin] with [buys] and no operations. */
    private fun operations(coin: String, buys: List<Portfolio.Purchase>, hidden: Boolean = false): AssetUiState {
        val m = model()
        m.tab = AssetTab.OPERATIONS
        val h = Portfolio.holdings(buys, emptyList()).first { it.coin == coin }
        m.show(coin, h, 1.0, h.quantity, buys, emptyList(), symbols, hidden, true)
        return m.state.value
    }

    /**
     * A purchase paid in another currency is said in it on the operations tab, as typed and with a coin price's
     * precision, whatever the display currency; hidden like any amount.
     */
    @Test fun aPurchasePaidInAnotherCurrencyIsSaidInIt() {
        val buys = listOf(
            buy("u1", "dogecoin", 500.0, .0812, "2026-01-10", 40.6),
            Portfolio.Purchase("g1", "dogecoin", 1000.0, "2026-02-10", Deal("GBP", .1234, 123.4, 1.3)),
            Portfolio.Purchase("e1", "ethereum", 2.0, "2026-02-10", Deal("EUR", 2400.0, 4810.0, 1.1)),
        )
        val doge = operations("dogecoin", buys)
        assertEquals(listOf("p:g1", "p:u1"), doge.ledger.map { it.key })
        assertEquals("по 0,1234 GBP · вложено 123,40 GBP", doge.ledger[0].detail.said(app))
        assertEquals("по $0,0812 · вложено $40,60", doge.ledger[1].detail.said(app))
        val eth = "по €2${nb}400,00 · вложено €4${nb}810,00"
        assertEquals(eth, operations("ethereum", buys).ledger.single().detail.said(app))
        Formats.rates = mapOf("RUB" to 90.0)
        try {
            Formats.currency = "RUB"
            assertEquals(eth, operations("ethereum", buys).ledger.single().detail.said(app))
            assertEquals("по 0,1234 GBP · вложено 123,40 GBP", operations("dogecoin", buys).ledger[0].detail.said(app))
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
        assertEquals("по •••• · вложено ••••",
            operations("ethereum", buys, hidden = true).ledger.single().detail.said(app))
    }

    /**
     * In euros each line says its record at the rate of its day (DisplayLedger): a purchase, a swap's two sides, a sale
     * and an income; a purchase paid in another currency as typed, and a fee as before. Each line keeps the stored
     * record, for editing. Today 0.9 euro for a dollar; on the records' days 0.92, 0.94, 0.93, 0.91 and 0.88.
     */
    @Test fun eachLineSaysItsRecordAtTheRateOfItsDay() {
        val buys = listOf(
            buy("b1", "ethereum", 1.0, 2000.0, "2026-01-10", 2010.0),
            buy("swap_7", "ethereum", .5, 3000.0, "2026-03-01", 1500.0),
            // A swap whose other side is not among the operations says only the trade's amount.
            buy("swap_9", "ethereum", .2, 3100.0, "2026-04-01", 620.0),
            Portfolio.Purchase("g1", "ethereum", 1.0, "2026-02-10", Deal("GBP", 2000.0, 2004.0, 1.3)),
        )
        val ops = listOf(
            Portfolio.BalanceOperation.sale("swap_7", "bitcoin", .025, 60000.0, 1500.0, "2026-03-01", "в ETH"),
            Portfolio.BalanceOperation.sale("s1", "ethereum", .25, 3200.0, 800.0, "2026-04-01", ""),
            Portfolio.BalanceOperation.income("i1", "ethereum", .1, 3100.0, 310.0, "2026-05-01", ""),
            Portfolio.BalanceOperation("f1", "ethereum", "fee", -.01, "2026-04-15", "сеть"),
        )
        val days = mapOf(
            LocalDate.of(2026, 1, 10) to .92, LocalDate.of(2026, 2, 10) to .94, LocalDate.of(2026, 3, 1) to .93,
            LocalDate.of(2026, 4, 1) to .91, LocalDate.of(2026, 5, 1) to .88,
        )
        val shown = DisplayLedger.of(buys, ops, DisplayLedger.Display("EUR", .9, LocalDate.of(2026, 6, 1)) { days[it] })
        Formats.rates = mapOf("EUR" to .9)
        try {
            Formats.currency = "EUR"
            fun ledger(coin: String): Map<String, LedgerLine> {
                val m = model()
                m.tab = AssetTab.OPERATIONS
                m.show(coin, null, null, null, buys, ops, symbols, false, true, shown.purchases, shown.operations)
                return m.state.value.ledger.associateBy { it.key }
            }
            val eth = ledger("ethereum")
            assertEquals(setOf("p:b1", "p:swap_7", "p:swap_9", "p:g1", "o:s1", "o:i1", "o:f1"), eth.keys)
            assertEquals("по €1${nb}840,00 · вложено €1${nb}849,20", eth.getValue("p:b1").detail.said(app))
            assertEquals("из BTC · сделка €1${nb}395,00", eth.getValue("p:swap_7").detail.said(app))
            assertEquals("сделка €564,20", eth.getValue("p:swap_9").detail.said(app))
            assertEquals("по 2${nb}000,00 GBP · вложено 2${nb}004,00 GBP", eth.getValue("p:g1").detail.said(app))
            assertEquals("по €2${nb}912,00 · получено €728,00", eth.getValue("o:s1").detail.said(app))
            assertEquals("по €2${nb}728,00 · доход €272,80", eth.getValue("o:i1").detail.said(app))
            assertEquals(UiText.Made("сеть"), eth.getValue("o:f1").detail)
            assertEquals("в ETH · сделка €1${nb}395,00", ledger("bitcoin").getValue("o:swap_7").detail.said(app))
            assertSame(buys[0], eth.getValue("p:b1").purchase)
            assertSame(buys[1], eth.getValue("p:swap_7").purchase)
            assertSame(ops[1], eth.getValue("o:s1").operation)
            assertSame(ops[2], eth.getValue("o:i1").operation)
        } finally { Formats.currency = "USD"; Formats.rates = emptyMap() }
    }

    /** In English the page says its texts in English. */
    @Test fun inEnglishThePageSaysItsTextsInEnglish() {
        AppLanguage.use(true)
        val overview = ethereum()
        assertEquals(listOf("Quantity", "Current price", "Invested", "Average buy price", "Profit / loss", "Return"),
            overview.statement.flatMap { listOf(said(it.first.label), said(it.second.label)) })
        val s = ledger()
        assertEquals(listOf("Swap", "Fee", "Purchase"), s.ledger.map { said(it.title) })
        val swap = s.ledger[0].detail.said(app)
        assertTrue(swap, swap.startsWith("from BTC · trade "))
        val purchase = s.ledger[2].detail.said(app)
        assertTrue(purchase, purchase.startsWith("at ") && purchase.contains(" · invested "))
        assertEquals("Purchase 10-01-2026. +1. Edit or delete", s.ledger[2].description(app))
        assertEquals(listOf("Bought", "Sold", "Fees", "Adjustments"),
            s.statement.flatMap { listOf(said(it.first.label), said(it.second.label)) })
        val m = model()
        m.show("solana", null, 152.0, null, emptyList(), emptyList(), symbols, false, true)
        assertEquals("Asset without purchases", said(m.state.value.note))
    }

    @Test fun tabSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        model(saved).tab = AssetTab.OPERATIONS
        assertEquals(AssetTab.OPERATIONS, model(saved).tab)
        assertEquals(AssetTab.OVERVIEW, AssetTab.of("chart"))
        assertEquals(AssetTab.OVERVIEW, model().tab)
    }
}
