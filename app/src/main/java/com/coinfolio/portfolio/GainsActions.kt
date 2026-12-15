package com.coinfolio.portfolio

import android.app.Activity
import com.coinfolio.portfolio.domain.CostMethod
import com.coinfolio.portfolio.domain.DisplayLedger
import java.util.function.BooleanSupplier

/**
 * «Отчёт о прибыли для налогов» from «Экспорт»: asks for a year that had sales or income, then for the cost method,
 * and shows what the open portfolio realised that year (GainsReport) in the display currency at each deal's day rate
 * and in USD. Only a calculation, and it says so. The choices act only for the account that asked, while amounts are
 * shown. GainsActionsTest pins it.
 */
internal class GainsActions(private val activity: Activity, private val host: BackupActions.Host) {
    /** Lists the years with a sale or an income, newest first; none says there is nothing to count. */
    fun choose() {
        if (!host.requireRevealed() || !host.requireLedgerReady()) return
        val years = years()
        if (years.isEmpty()) {
            host.toast(text(R.string.gains_nothing))
            return
        }
        val session = host.session()
        host.question().setTitle(text(R.string.gains_report))
            .setItems(years.map { it.toString() }.toTypedArray()) { _, index ->
                if (still(session)) chooseMethod(years[index], session)
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    private fun chooseMethod(year: Int, session: BooleanSupplier) {
        val methods = CostMethod.values()
        host.question().setTitle(text(R.string.gains_choose_method))
            .setItems(methods.map { text(METHODS.getValue(it)) }.toTypedArray()) { _, index ->
                if (still(session)) show(year, methods[index])
            }
            .setNegativeButton(text(R.string.cancel), null)
            .show()
    }

    /** The year's totals by [method]: the method, each amount in the display currency and in USD, and the notes. */
    private fun show(year: Int, method: CostMethod) {
        val report = GainsReport.of(host.purchases(), host.operations(), display(), method, year)
        host.question().setTitle(Texts.get(activity, R.string.gains_title, year))
            .setMessage(describe(report))
            .setNegativeButton(text(R.string.close), null)
            .show()
    }

    private fun describe(report: GainsReport): String {
        val titles = report.header(activity).drop(COLUMNS)
        val codes = if (titles.size > AMOUNTS) listOf(report.code, USD) else listOf(USD)
        val blocks = codes.mapIndexed { i, code ->
            val lines = titles.subList(i * AMOUNTS, (i + 1) * AMOUNTS)
                .zip(report.totals.subList(i * AMOUNTS, (i + 1) * AMOUNTS)) { title, amount ->
                    "$title: ${Formats.moneyIn(amount, code)}"
                }
            val atDayRate = if (code == USD) null else Texts.get(activity, R.string.gains_at_day_rate, code)
            (listOfNotNull(atDayRate) + lines).joinToString("\n")
        }
        val notes = listOfNotNull(
            report.atTodaysRate.takeIf { it > 0 }
                ?.let { Texts.plural(activity, R.plurals.gains_todays_rate, it, it) },
            text(R.string.gains_only_calculation),
        )
        return (listOf(text(METHODS.getValue(report.method))) + blocks + notes.joinToString("\n"))
            .joinToString("\n\n")
    }

    /** The display currency, or USD alone for bitcoin: a tax report is in money. */
    private fun display(): DisplayLedger.Display {
        val shown = host.display()
        return if (shown.code == BTC) DisplayLedger.Display(USD, null, shown.today, shown.days) else shown
    }

    private fun years(): List<Int> = host.operations()
        .filter { it.isSale || it.isIncome }
        .mapNotNull { it.date.take(YEAR_DIGITS).toIntOrNull() }
        .distinct()
        .sortedDescending()

    private fun still(session: BooleanSupplier) = session.asBoolean && host.requireRevealed()

    private fun text(id: Int): String = Texts.get(activity, id)

    private companion object {
        const val USD = "USD"
        const val BTC = "BTC"
        const val YEAR_DIGITS = 4

        /** Date, kind, coin and quantity come before the amounts in the report's columns. */
        const val COLUMNS = 4

        /** Proceeds, cost, gain and income in each currency. */
        const val AMOUNTS = 4
        val METHODS = mapOf(
            CostMethod.FIFO to R.string.gains_fifo,
            CostMethod.LIFO to R.string.gains_lifo,
            CostMethod.AVERAGE to R.string.gains_average,
        )
    }
}
