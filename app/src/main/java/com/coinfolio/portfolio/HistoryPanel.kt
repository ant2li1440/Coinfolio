package com.coinfolio.portfolio

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.history.HistoryControlRows
import com.coinfolio.portfolio.ui.history.HistoryControls
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.OptionColors
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/**
 * The history panel of a page (a coin's, «История», «Аналитика»), as one view drawn by Compose, laid out as
 * HistoryCharts laid it out with a view for each: at its head the page's [title] over it, if it has one («История»,
 * «История портфеля», drawn as ViewKit.addNote drew a title), 8dp over the [controls] (the periods and the chart types,
 * in [colors]); under them a [note] in place of the chart (the amounts hidden, the portfolio or its chart still being
 * prepared, a history that could not be calculated) drawn as ViewKit.addNote drew one, or the chart's [block] (when the
 * history has a value to show) and the [status] lines under it; at its end, the lines [after] them (the warning of a
 * damaged history, the quotes' status). All of it is given before the view is placed on the page. Only made from code
 * (HistoryCharts), never from a layout file, so it needs no layout constructors.
 */
@SuppressLint("ViewConstructor")
internal class HistoryPanel(
    context: Context,
    private val controls: HistoryControlRows,
    private val colors: OptionColors,
    private val motion: BooleanSupplier,
) : AbstractComposeView(context) {
    /** A line of [size] sp in [color]. */
    private class Line(val text: String, val size: Int, val color: Int)

    private var titleLine: Line? = null
    private var note: Line? = null

    /** The title over the panel; null without one. */
    val title: String?
        get() = titleLine?.text

    /** The chart with its readout and explanation; null while the panel has none. */
    var block: ChartBlock? = null
        private set

    /** The lines under the chart; null while the panel has none. */
    var status: HistoryStatus? = null
        private set

    /** The lines at the end of the panel, under the chart's: the page's own (HistoryPage). */
    val after = mutableListOf<HistoryStatus>()

    /** The title over the panel, in [color]. */
    fun title(text: String, color: Int) {
        titleLine = Line(text, TITLE_SP, color)
    }

    /** A note under the controls, in place of the chart. */
    fun note(text: String, size: Int, color: Int) {
        note = Line(text, size, color)
    }

    /** The chart's [block] (null when the history has no value to show) and the [status] lines under it. */
    fun chart(block: ChartBlock?, status: HistoryStatus) {
        this.block = block
        this.status = status
    }

    @Composable override fun Content() {
        Column(Modifier.fillMaxWidth()) {
            titleLine?.let {
                KitSpaced(it.text, it.size.sp, it.color, bold = true)
                Spacer(Modifier.height(kitPixels(TITLE_GAP_DP)))
            }
            HistoryControls(controls, colors, motion)
            note?.let { KitSpaced(it.text, it.size.sp, it.color) }
            block?.Content()
            status?.Content()
            for (lines in after) lines.Content()
        }
    }

    private companion object {
        const val TITLE_SP = 21

        /** Between the title and the controls, as HistoryCharts placed the panel under the title. */
        const val TITLE_GAP_DP = 8
    }
}
