package com.coinfolio.portfolio.ui.history

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.KitOptions
import com.coinfolio.portfolio.ui.kit.OptionColors
import com.coinfolio.portfolio.ui.kit.OptionRow
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer

/**
 * The history panel's chart types ([charts]) and, while the profit chart is shown, its units ([units], else
 * null); what a choice in each does ([chooseChart], [chooseUnits]).
 */
class ChartTypeRows(
    val charts: OptionRow,
    val units: OptionRow?,
    val chooseChart: IntConsumer,
    val chooseUnits: IntConsumer,
)

/** The history panel's [periods] and what a choice does ([choosePeriod]); its chart [types], if it shows them. */
class HistoryControlRows(val periods: OptionRow, val choosePeriod: IntConsumer, val types: ChartTypeRows?)

/** The controls at the head of the history panel, drawn by Compose as one view. */
object HistoryControls {
    @JvmStatic
    fun view(context: Context, rows: HistoryControlRows, colors: OptionColors, motion: BooleanSupplier): View =
        ComposeView(context).apply { setContent { Controls(rows, colors, motion) } }
}

/** The chart types are this far under the periods (a LinearLayout margin, as before). */
private const val LINE_GAP_DP = 8

/** The units row is this wide, this far after the chart types. */
private const val UNITS_DP = 96
private const val UNITS_GAP_DP = 8

/** The periods and, under them, the line of chart types: as the rows of Views were. */
@Composable
private fun Controls(rows: HistoryControlRows, colors: OptionColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth()) {
        KitOptions(rows.periods, colors, motion) { rows.choosePeriod.accept(it) }
        rows.types?.let {
            Spacer(Modifier.height(kitPixels(LINE_GAP_DP)))
            Types(it, colors, motion)
        }
    }
}

/**
 * The chart types take what the units (and the gap before them, not part of either row: a LinearLayout
 * margin) leave.
 */
@Composable
private fun Types(rows: ChartTypeRows, colors: OptionColors, motion: BooleanSupplier) {
    Row(Modifier.fillMaxWidth()) {
        KitOptions(rows.charts, colors, motion, Modifier.weight(1f)) { rows.chooseChart.accept(it) }
        rows.units?.let { units ->
            Spacer(Modifier.width(kitPixels(UNITS_GAP_DP)))
            KitOptions(units, colors, motion, Modifier.width(kitPixels(UNITS_DP))) { rows.chooseUnits.accept(it) }
        }
    }
}
