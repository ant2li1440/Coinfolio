package com.coinfolio.portfolio

import android.graphics.Point
import android.graphics.Rect
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.IntPredicate
import kotlin.math.roundToInt

/**
 * One chart of the value history with what goes around it, drawn by Compose in the history panel (HistoryPanel), laid
 * out as ChartPanel laid it out with a view for each: the [readout] of the date picked (with the [calendar], if the
 * chart has one), 6dp under it the chart ([HistoryChart] of [state]), 220dp tall, and under the chart its
 * [explanation], an 11sp note in [muted]. Every finger that comes down on the chart is told to [fingerDown] first; a
 * tap on the chart clicks as a view does and tells [click]. Two fingers spread or pinched over the chart [step] its
 * period: -1 a shorter one, 1 a longer one (true: the period changed).
 */
@Suppress("LongParameterList") // what ChartPanel gave its views one by one
internal class ChartBlock(
    val state: ChartState,
    private val readout: ChartReadout,
    private val calendar: ReadoutCalendar?,
    private val explanation: String,
    private val muted: Int,
    private val fingerDown: Runnable,
    private val click: Runnable,
    private val step: IntPredicate,
) {
    /** The view that draws the block, once the block is laid out in it. */
    private var host: View? = null

    /** Where the block is in [host], in its pixels, once it is laid out. */
    var place: Rect? = null
        private set

    /** Where the chart is in [host]. */
    private var chart: Rect? = null

    /** Whether any of the chart is on screen, as a view of the chart alone would say of itself. */
    fun chartSeen(): Boolean {
        val view = host
        val bounds = chart
        val visible = Rect()
        val origin = Point()
        return view != null && bounds != null && view.getGlobalVisibleRect(visible, origin) && visible.intersect(
            origin.x + bounds.left, origin.y + bounds.top, origin.x + bounds.right, origin.y + bounds.bottom,
        )
    }

    @Composable fun Content() {
        val view = LocalView.current
        Column(
            Modifier.fillMaxWidth().onGloballyPositioned { placed ->
                host = view
                place = placed.boundsInRoot().pixels()
            },
        ) {
            readout.Content(calendar)
            Spacer(Modifier.height(kitPixels(GAP_DP)))
            HistoryChart(
                state,
                Modifier.fillMaxWidth().height(kitPixels(CHART_DP)).onGloballyPositioned { placed ->
                    chart = placed.boundsInRoot().pixels()
                },
                { fingerDown.run() },
                { step.test(it) },
            ) {
                // A tap on the chart sounds as a view's click does.
                view.playSoundEffect(SoundEffectConstants.CLICK)
                click.run()
                true
            }
            KitSpaced(explanation, EXPLANATION_SP.sp, muted)
        }
    }

    /** These bounds in whole pixels. */
    private fun androidx.compose.ui.geometry.Rect.pixels() =
        Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

    private companion object {
        const val GAP_DP = 6
        const val CHART_DP = 220
        const val EXPLANATION_SP = 11
    }
}
