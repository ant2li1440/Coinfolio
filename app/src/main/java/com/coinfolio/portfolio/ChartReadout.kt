package com.coinfolio.portfolio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.kitLineScaled
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/** The calendar beside the date: its icon button's [look], what a screen reader hears ([label]), what it [opens]. */
class ReadoutCalendar(val look: IconLook, val label: String, val motion: BooleanSupplier, val opens: Runnable)

/**
 * What a history chart says above itself about the date picked on it, drawn by Compose (in the chart's block,
 * ChartBlock) as ChartPanel drew it with TextViews: the date (beside the calendar), the chart's figure in its
 * colour and the facts of the date. The chart tells it each date picked, also from the background of a page that is
 * gone, so a change is written in its own snapshot and applied at once (as HistoryStatus's changing line).
 */
class ChartReadout(private val muted: Int, ink: Int) {
    private val date = mutableStateOf("")
    private val figure = mutableStateOf("")
    private val tone = mutableIntStateOf(ink)
    private val lines = mutableStateOf("")

    /** The moment of the point picked last (epoch ms), or null before any: the calendar opens on its day. */
    var at: Long? = null

    /**
     * The readout: a line of at least 48dp with the date, 12sp semi-bold and centred in its height, and the
     * [calendar] (if the chart has one) at its end; under it the chart's figure in Cormorant, then the facts of the
     * date, one to a line, with a little more air between lines.
     */
    @Composable
    fun Content(calendar: ReadoutCalendar?) {
        Column(Modifier.fillMaxWidth()) {
            // At least 48dp: taller when the date takes two lines (with the system's type made much larger).
            val heading = Modifier.fillMaxWidth().heightIn(min = kitPixels(HEADING_DP))
            Row(heading, verticalAlignment = KitCenterVertically) {
                KitLabel(date.value, kitType(STAMP.sp, bold = true), muted, Modifier.weight(1f))
                calendar?.let { picker ->
                    KitIconButton(picker.look, picker.label, picker.motion) { picker.opens.run() }
                }
            }
            KitLabel(figure.value, kitType(VALUE.sp, bold = true), tone.intValue)
            KitLabel(lines.value, kitLineScaled(kitType(FACTS.sp), SPACING), muted)
        }
    }

    /** Shows [stamp], [value] in [color] and the [facts] of a date. */
    fun show(stamp: String, value: String, color: Int, facts: String) {
        Snapshot.withMutableSnapshot {
            date.value = stamp
            figure.value = value
            tone.intValue = color
            lines.value = facts
        }
    }

    private companion object {
        const val HEADING_DP = 48
        const val STAMP = 12
        const val VALUE = 20
        const val FACTS = 12
        const val SPACING = 1.15f
    }
}
