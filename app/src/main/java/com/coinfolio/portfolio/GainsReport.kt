package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.XlsxExport
import com.coinfolio.portfolio.domain.CostMethod
import com.coinfolio.portfolio.domain.DisplayLedger
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.RealizedGains
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * What sales realised and what income came in one calendar year by one cost method, as tables for a tax return: each
 * sale and income in the display currency at the rate of its own day, and in USD beside it. Only a calculation, no
 * advice; the app's own figures stay at the average cost.
 */
class GainsReport private constructor(
    val year: Int,
    val method: CostMethod,
    /** The year's sales and income in USD. */
    val usd: RealizedGains,
    /** The display currency, when it is not USD and today's rate is known. */
    private val shown: Shown?,
) {
    /**
     * The display currency [code], its units for a dollar today ([rate]), and the year's sales and income in dollars
     * at today's rate (DisplayLedger): times [rate], in the currency at each day's rate. [atTodaysRate] records up to
     * the year's end took today's rate, as their day's was not known.
     */
    private class Shown(val code: String, val rate: Double, val gains: RealizedGains, val atTodaysRate: Int)

    /** The display currency's code; USD when the amounts are in dollars only. */
    val code: String get() = shown?.code ?: USD

    /** Records up to the year's end whose day's rate was not known, so they took today's. */
    val atTodaysRate: Int get() = shown?.atTodaysRate ?: 0

    /** Proceeds, the cost of the coins sold, the gain and the income: in the display currency, then in USD. */
    val totals: List<Double>
        get() = shown?.let { s -> amounts(s.gains).map { it * s.rate } }.orEmpty() + amounts(usd)

    private fun amounts(gains: RealizedGains) = listOf(gains.proceeds, gains.cost, gains.gain, gains.income)

    /** The column titles: date, kind, coin, quantity, then the four amounts in the display currency and in USD. */
    fun header(context: Context): List<String> {
        val codes = listOfNotNull(shown?.code, USD)
        val amounts = codes.flatMap { c -> AMOUNTS.map { Texts.get(context, it, c) } }
        return listOf(R.string.date, R.string.sheet_kind, R.string.coin, R.string.quantity)
            .map { Texts.get(context, it) } + amounts
    }

    /**
     * A row for each income and each sale, by date: the date, the kind, the coin as [coin] names it, the quantity,
     * then proceeds, cost and gain for a sale or the income for an income, as [money] makes them, in each currency.
     */
    fun rows(context: Context, coin: (String) -> String, money: (Double) -> Any): List<List<Any?>> {
        val rate = shown?.rate
        fun cells(inShown: List<Double?>, inUsd: List<Double?>) =
            (rate?.let { r -> inShown.map { a -> a?.let { it * r } } }.orEmpty() + inUsd).map { it?.let(money) }
        val other = shown?.gains ?: usd
        val income = Texts.get(context, R.string.gains_income)
        val sale = Texts.get(context, R.string.gains_sale)
        val incomes = usd.incomes.zip(other.incomes) { u, s ->
            u.date to listOf(day(u.date), income, coin(u.coin), u.quantity) + cells(incomeAmounts(s), incomeAmounts(u))
        }
        val sales = usd.sales.zip(other.sales) { u, s ->
            u.date to listOf(day(u.date), sale, coin(u.coin), u.quantity) + cells(saleAmounts(s), saleAmounts(u))
        }
        return (incomes + sales).sortedBy { it.first }.map { it.second }
    }

    private fun incomeAmounts(income: RealizedGains.Income) = listOf(null, null, null, income.value)

    private fun saleAmounts(sale: RealizedGains.Sale) = listOf(sale.proceeds, sale.cost, sale.gain, null)

    /** The report as CSV: the header and the rows, commas between, amounts to the cent with a point. */
    fun csv(context: Context, coin: (String) -> String): String {
        val lines = listOf(header(context)) + rows(context, coin) { cents(it) }
        return lines.joinToString("\n", postfix = "\n") { row -> row.joinToString(",") { cell(it) } }
    }

    /** The report as XLSX sheets: the rows, then the method, the year, the totals and what the report is not. */
    fun sheets(context: Context, coin: (String) -> String): List<XlsxExport.Sheet> {
        val header = header(context)
        val deals = XlsxExport.Sheet(
            Texts.get(context, R.string.gains_sheet, year), header, rows(context, coin) { XlsxExport.Money(it) },
            ROW_WIDTHS + List(header.size - ROW_WIDTHS.size) { MONEY_WIDTH },
        )
        val summary = listOf(listOf<Any?>(Texts.get(context, R.string.gains_year), year)) +
            header.drop(ROW_WIDTHS.size).zip(totals) { title, amount -> listOf(title, XlsxExport.Money(amount)) } +
            listOfNotNull(
                atTodaysRate.takeIf { it > 0 }
                    ?.let { listOf(Texts.plural(context, R.plurals.gains_todays_rate, it, it)) },
                listOf(Texts.get(context, R.string.gains_only_calculation)),
            )
        val chosen = listOf(Texts.get(context, R.string.gains_method), Texts.get(context, METHODS.getValue(method)))
        val sums = XlsxExport.Sheet(
            Texts.get(context, R.string.gains_totals), chosen, summary, listOf(SUMMARY_WIDTH, METHOD_WIDTH),
        )
        return listOf(deals, sums)
    }

    companion object {
        private const val USD = "USD"
        private const val QUOTED = ",\"\n\r"
        private const val MONEY_WIDTH = 18
        private const val SUMMARY_WIDTH = 28
        private const val METHOD_WIDTH = 44
        private val ROW_WIDTHS = listOf(12, 10, 14, 16)
        private val AMOUNTS =
            listOf(R.string.gains_proceeds, R.string.gains_cost, R.string.gains_gain, R.string.gains_income_in)
        private val METHODS = mapOf(
            CostMethod.FIFO to R.string.gains_fifo,
            CostMethod.LIFO to R.string.gains_lifo,
            CostMethod.AVERAGE to R.string.gains_average,
        )

        /**
         * The report of [year] by [method] for [purchases] and [operations], in the [display] currency and USD.
         * Records after the year change nothing in it, so they are left out and not counted at today's rate.
         */
        @JvmStatic
        fun of(
            purchases: List<Portfolio.Purchase>,
            operations: List<Portfolio.BalanceOperation>,
            display: DisplayLedger.Display,
            method: CostMethod,
            year: Int,
        ): GainsReport {
            val next = (year + 1).toString()
            val bought = purchases.filter { it.date < next }
            val done = operations.filter { it.date < next }
            val now = display.now?.takeIf { it.isFinite() && it > 0 && display.code != USD }
            val shown = if (now == null) null else DisplayLedger.of(bought, done, display).let {
                val gains = RealizedGains.count(it.purchases, it.operations, method).inYear(year)
                Shown(display.code, now, gains, it.atTodaysRate)
            }
            return GainsReport(year, method, RealizedGains.count(bought, done, method).inYear(year), shown)
        }

        private fun day(date: String): Any = try {
            LocalDate.parse(date)
        } catch (ignored: DateTimeParseException) {
            date
        }

        private fun cents(amount: Double): String =
            if (amount.isFinite()) BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).toPlainString() else ""

        /** A CSV cell: a number in plain digits; a text in quotes when it holds a comma, a quote or a line break. */
        private fun cell(value: Any?): String = when (value) {
            null -> ""
            is Double -> BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
            is String -> if (value.any { it in QUOTED }) {
                "\"" + value.replace("\"", "\"\"") + "\""
            } else {
                value
            }
            else -> value.toString()
        }
    }
}
