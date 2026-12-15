package com.coinfolio.portfolio

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.LifecycleOwner
import com.coinfolio.portfolio.domain.CostMethod
import java.util.function.Consumer

/**
 * The gains report in a file: [ask] opens the system picker for an Excel or a CSV file named by the portfolio, the
 * year and the method, and FileRequests keeps the year and the method until the picker answers, as the screen may be
 * made again meanwhile; [write] then counts the report again from the ledger as it is and writes it. GainsActionsTest
 * and GainsFlowTest pin it.
 */
internal class GainsFiles(private val activity: Activity, private val host: BackupActions.Host) {
    /** Asks where to save the report of [year] by [method] as [kind], BackupActions.GAINS_CSV or GAINS_XLSX. */
    fun ask(kind: Int, year: Int, method: CostMethod) {
        val csv = kind == BackupActions.GAINS_CSV
        val book = host.bookName()?.let { "-" + it.replace(NOT_IN_NAME, "_") }.orEmpty()
        val name = "Coinfolio$book-gains-$year-${method.name.lowercase()}.${if (csv) "csv" else "xlsx"}"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (csv) CSV_TYPE else XLSX_TYPE)
            .putExtra(Intent.EXTRA_TITLE, name)
        host.requestFile(kind, intent, "$year$SPLIT${method.name}")
    }

    /**
     * Writes to [uri] the report of [choice] (the year and the method, as [ask] asked for it) as [kind], counted from
     * the ledger as it is now; a coin is named by its ticker. What it says is said only to the account that asked.
     */
    fun write(uri: Uri, kind: Int, choice: String?) {
        val parts = choice?.split(SPLIT)
        val year = parts?.firstOrNull()?.toIntOrNull()
        val method = CostMethod.values().firstOrNull { it.name == parts?.getOrNull(1) }
        if (year == null || method == null) {
            host.toast(text(R.string.gains_write_failed))
            return
        }
        val session = host.session()
        val report = GainsReport.of(host.purchases(), host.operations(), host.reportDisplay(), method, year)
        val coin = { id: String -> host.asset(id).symbol }
        val owner = activity as LifecycleOwner
        val done = Consumer<Exception?> { error ->
            val said = if (error == null) R.string.gains_saved else R.string.gains_write_failed
            if (session.asBoolean) host.toast(text(said))
        }
        val files = AppContainer.of(activity).files
        if (kind == BackupActions.GAINS_CSV) files.writeTextIn(owner, uri, report.csv(activity, coin), done)
        else files.writeXlsxIn(owner, uri, report.sheets(activity, coin), done)
    }

    private fun text(id: Int): String = Texts.get(activity, id)

    private companion object {
        /** Between the year and the method in what FileRequests keeps. */
        const val SPLIT = ":"
        const val CSV_TYPE = "text/csv"
        const val XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

        /** What a portfolio's name loses in a file name, as in «Экспорт в Excel». */
        val NOT_IN_NAME = Regex("[^\\p{L}\\p{N}]+")
    }
}
