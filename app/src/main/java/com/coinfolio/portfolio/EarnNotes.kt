package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.BybitClient
import com.coinfolio.portfolio.data.EarnReading
import com.coinfolio.portfolio.data.Exchanges
import java.time.ZoneId

/** What an exchange's page says when its earn products could not be read. */
object EarnNotes {
    /**
     * That the key of [exchange] may not see them, that the amounts shown are of an earlier reading, or that they are
     * not in the total at all; null when each of [readings] is of now.
     */
    @JvmStatic
    fun said(context: Context, exchange: String, readings: List<EarnReading>): String? {
        val failed = readings.filter { it.failure != null }
        val bybit = exchange == Exchanges.BYBIT
        val (denied, silent) = failed.partition { bybit && it.failure == BybitClient.NO_PERMISSION }
        val kept = failed.filter { it.positions.isNotEmpty() }
        val lost = silent.filter { it.at == 0L }
        val lines = listOfNotNull(
            if (denied.isEmpty()) null else Texts.get(context, R.string.earn_needs_permission),
            kept.minOfOrNull { it.at }?.let { at ->
                val day = Texts.date(context, R.string.date_day_time, at, ZoneId.systemDefault())
                Texts.get(context, R.string.earn_kept, day)
            },
            if (lost.isEmpty()) null else notRead(context, lost.firstNotNullOfOrNull { it.failure?.ifEmpty { null } }),
        )
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun notRead(context: Context, code: String?): String =
        if (code == null) Texts.get(context, R.string.earn_not_read)
        else Texts.get(context, R.string.earn_not_read_code, code)
}
