package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.XlsxExport
import com.coinfolio.portfolio.domain.CostMethod
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The realized gains tables: the year's sales and income by a cost method, in the display currency at each day's
 * rate and in USD, as CSV and as XLSX sheets. Amounts are worked out by hand from the records below.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GainsReportTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val today = LocalDate.of(2026, 12, 15)

    private val purchases = listOf(
        Portfolio.Purchase("b1", "bitcoin", 1.0, 20_000.0, "2023-05-01", 20_000.0),
        Portfolio.Purchase("b2", "bitcoin", 1.0, 40_000.0, "2024-01-10", 40_000.0),
        Portfolio.Purchase("b3", "bitcoin", 1.0, 50_000.0, "2025-06-01", 50_000.0),
    )
    private val operations = listOf(
        Portfolio.BalanceOperation.income("i1", "solana", 5.0, 120.0, 600.0, "2024-02-01", ""),
        Portfolio.BalanceOperation.sale("s1", "bitcoin", 1.0, 50_000.0, 50_000.0, "2024-03-01", ""),
        Portfolio.BalanceOperation.sale("s2", "bitcoin", 0.5, 60_000.0, 30_000.0, "2025-02-01", ""),
    )

    /** Euros for a dollar on each day; today 0.92. The 2025-06-01 purchase has none: it is after 2024. */
    private val euroDays = mapOf(
        "2023-05-01" to 0.9, "2024-01-10" to 0.9, "2024-02-01" to 0.93, "2024-03-01" to 0.95, "2025-02-01" to 0.96,
    )

    private fun names(coin: String) = mapOf("bitcoin" to "BTC", "solana" to "SOL").getValue(coin)

    private fun euros(days: Map<String, Double> = euroDays) =
        DisplayLedger.Display("EUR", 0.92, today) { days[it.toString()] }

    private fun report(display: DisplayLedger.Display, method: CostMethod = CostMethod.FIFO, year: Int = 2024) =
        GainsReport.of(purchases, operations, display, method, year)

    private fun assertMoney(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, 0.005) }
    }

    @Before fun russian() {
        AppLanguage.use(false)
    }

    @After fun russianAgain() {
        AppLanguage.use(false)
    }

    @Test fun dollarsOnlyHaveOneSetOfAmounts() {
        val csv = report(DisplayLedger.Display("USD", 1.0, today) { null }).csv(context, ::names)

        assertEquals(
            "Дата,Вид,Монета,Количество,Выручка (USD),Стоимость монет (USD),Прибыль (USD),Доход (USD)\n" +
                "2024-02-01,Доход,SOL,5,,,,600.00\n" +
                "2024-03-01,Продажа,BTC,1,50000.00,20000.00,30000.00,\n",
            csv,
        )
    }

    @Test fun withoutTodaysRateTheReportIsInDollars() {
        val report = report(DisplayLedger.Display("EUR", null, today) { 0.9 })

        assertEquals("USD", report.code)
        assertEquals(8, report.header(context).size)
        assertMoney(listOf(50_000.0, 20_000.0, 30_000.0, 600.0), report.totals)
    }

    @Test fun eachDealIsInTheCurrencyOfItsDayAndInDollars() {
        val report = report(euros())

        assertEquals(
            "Дата,Вид,Монета,Количество," +
                "Выручка (EUR),Стоимость монет (EUR),Прибыль (EUR),Доход (EUR)," +
                "Выручка (USD),Стоимость монет (USD),Прибыль (USD),Доход (USD)\n" +
                "2024-02-01,Доход,SOL,5,,,,558.00,,,,600.00\n" +
                "2024-03-01,Продажа,BTC,1,47500.00,18000.00,29500.00,,50000.00,20000.00,30000.00,\n",
            report.csv(context, ::names),
        )
        assertEquals(0, report.atTodaysRate)
        assertMoney(
            listOf(47_500.0, 18_000.0, 29_500.0, 558.0, 50_000.0, 20_000.0, 30_000.0, 600.0),
            report.totals,
        )
    }

    @Test fun theMethodChoosesWhichCoinsWereSold() {
        // LIFO sells the 2024 bitcoin: 40,000 USD, 36,000 EUR at 0.9; the average costs 30,000 USD, 27,000 EUR.
        assertMoney(
            listOf(47_500.0, 36_000.0, 11_500.0, 558.0, 50_000.0, 40_000.0, 10_000.0, 600.0),
            report(euros(), CostMethod.LIFO).totals,
        )
        assertMoney(
            listOf(47_500.0, 27_000.0, 20_500.0, 558.0, 50_000.0, 30_000.0, 20_000.0, 600.0),
            report(euros(), CostMethod.AVERAGE).totals,
        )
    }

    @Test fun anotherYearHasOnlyItsOwnDeals() {
        // FIFO sold the 2023 bitcoin in 2024, so half of the 2024 one goes in 2025: 20,000 USD, 18,000 EUR.
        val report = report(euros(), year = 2025)

        assertEquals(
            listOf("2025-02-01,Продажа,BTC,0.5,28800.00,18000.00,10800.00,,30000.00,20000.00,10000.00,"),
            report.csv(context, ::names).lines().drop(1).filter { it.isNotEmpty() },
        )
        assertMoney(listOf(28_800.0, 18_000.0, 10_800.0, 0.0, 30_000.0, 20_000.0, 10_000.0, 0.0), report.totals)
        assertEquals(0, report(euros(), year = 2023).usd.sales.size)
    }

    @Test fun aDayWithoutItsRateTakesTodaysAndIsCounted() {
        // The 2024 sale takes 0.92; the 2025 sale has no rate either but is after the year, so it is not counted.
        val report = report(euros(euroDays - "2024-03-01" - "2025-02-01"))

        assertEquals(1, report.atTodaysRate)
        assertMoney(
            listOf(46_000.0, 18_000.0, 28_000.0, 558.0, 50_000.0, 20_000.0, 30_000.0, 600.0),
            report.totals,
        )
        assertEquals(
            listOf("1 запись по сегодняшнему курсу: курс её дня неизвестен."),
            report.sheets(context, ::names)[1].rows.let { it[it.size - 2] },
        )
    }

    @Test fun sheetsHoldTheDealsAndTheTotals() {
        val sheets = report(euros()).sheets(context, ::names)

        assertEquals(listOf("Сделки 2024", "Итоги"), sheets.map { it.name })
        val deals = sheets[0]
        assertEquals(report(euros()).header(context), deals.header)
        assertEquals(deals.header.size, deals.widths.size)
        val income = deals.rows[0]
        assertEquals(listOf(LocalDate.of(2024, 2, 1), "Доход", "SOL", 5.0, null, null, null), income.take(7))
        assertMoney(listOf(558.0, 600.0), listOf(income[7], income[11]).map { (it as XlsxExport.Money).amount })
        val totals = sheets[1]
        assertEquals(listOf("Метод", "FIFO — первыми продаются ранние покупки"), totals.header)
        assertEquals(listOf<Any?>("Год", 2024), totals.rows[0])
        assertEquals(deals.header.drop(4), totals.rows.subList(1, 9).map { it[0] })
        assertMoney(
            listOf(47_500.0, 18_000.0, 29_500.0, 558.0, 50_000.0, 20_000.0, 30_000.0, 600.0),
            totals.rows.subList(1, 9).map { (it[1] as XlsxExport.Money).amount },
        )
        assertEquals(
            listOf(listOf("Только расчёт, не налоговая и не юридическая консультация.")),
            totals.rows.drop(9),
        )
        val file = ByteArrayOutputStream()
        XlsxExport.write(file, sheets)
        assertTrue(file.size() > 0)
    }

    @Test fun englishTitles() {
        AppLanguage.use(true)
        val report = report(euros(), CostMethod.AVERAGE)

        assertEquals(
            listOf(
                "Date", "Kind", "Coin", "Quantity",
                "Proceeds (EUR)", "Cost of coins (EUR)", "Gain (EUR)", "Income (EUR)",
                "Proceeds (USD)", "Cost of coins (USD)", "Gain (USD)", "Income (USD)",
            ),
            report.header(context),
        )
        val sheets = report.sheets(context, ::names)
        assertEquals(listOf("Deals 2024", "Totals"), sheets.map { it.name })
        assertEquals(listOf("Income", "Sale"), sheets[0].rows.map { it[1] })
        assertEquals(listOf("Method", "Average cost — as in the app"), sheets[1].header)
        assertEquals(listOf("Only a calculation, not tax or legal advice."), sheets[1].rows.last())
    }

    @Test fun rowsGoByDate() {
        // FIFO: 2 of 10 SOL bought for 1,000 cost 200; the income comes after the sale.
        val bought = listOf(Portfolio.Purchase("p", "solana", 10.0, 100.0, "2024-01-01", 1_000.0))
        val operations = listOf(
            Portfolio.BalanceOperation.income("i", "solana", 1.0, 150.0, 150.0, "2024-05-01", ""),
            Portfolio.BalanceOperation.sale("s", "solana", 2.0, 120.0, 240.0, "2024-03-01", ""),
        )
        val dollars = DisplayLedger.Display("USD", 1.0, today) { null }

        assertEquals(
            listOf("2024-03-01,Продажа,SOL,2,240.00,200.00,40.00,", "2024-05-01,Доход,SOL,1,,,,150.00"),
            GainsReport.of(bought, operations, dollars, CostMethod.FIFO, 2024).csv(context, ::names)
                .lines().drop(1).filter { it.isNotEmpty() },
        )
    }

    @Test fun csvQuotesTextsWithCommasAndQuotes() {
        val csv = report(DisplayLedger.Display("USD", 1.0, today) { null }).csv(context) { "Coin, \"$it\"" }

        assertEquals(
            "2024-03-01,Продажа,\"Coin, \"\"bitcoin\"\"\",1,50000.00,20000.00,30000.00,",
            csv.lines()[2],
        )
    }
}
