package com.coinfolio.portfolio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.view.SoundEffectConstants
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitPixels
import kotlin.math.roundToInt

/**
 * One chart of the value history with what goes around it, as one view drawn by Compose, laid out as ChartPanel
 * laid it out with a view for each: the [readout] of the date picked (with the [calendar], if the chart has one),
 * 6dp under it the chart ([HistoryChart] of [state]), 220dp tall, and under the chart its [explanation], an 11sp
 * note in [muted]. Every finger that comes down on the chart is told to [fingerDown] first; a tap on the chart
 * clicks as a view does and tells [click]. Only made from code (ChartPanel), never from a layout file, so it needs no
 * layout constructors.
 */
@SuppressLint("ViewConstructor")
@Suppress("LongParameterList") // what ChartPanel gave its views one by one
internal class ChartBlock(
    context: Context,
    val state: ChartState,
    private val readout: ChartReadout,
    private val calendar: ReadoutCalendar?,
    private val explanation: String,
    private val muted: Int,
    private val fingerDown: Runnable,
    private val click: Runnable,
) : AbstractComposeView(context) {
    /** Where the chart is in this view, in its pixels, once it is laid out. */
    private var chart: Rect? = null

    /** Whether any of the chart is on screen, as a view of the chart alone would say of itself. */
    fun chartSeen(): Boolean {
        val bounds = chart
        val visible = Rect()
        val origin = Point()
        return bounds != null && getGlobalVisibleRect(visible, origin) && visible.intersect(
            origin.x + bounds.left, origin.y + bounds.top, origin.x + bounds.right, origin.y + bounds.bottom,
        )
    }

    @Composable override fun Content() {
        Column(Modifier.fillMaxWidth()) {
            readout.Content(calendar)
            Spacer(Modifier.height(kitPixels(GAP_DP)))
            HistoryChart(
                state,
                Modifier.fillMaxWidth().height(kitPixels(CHART_DP)).onGloballyPositioned { placed ->
                    val box = placed.boundsInRoot()
                    chart = Rect(
                        box.left.roundToInt(), box.top.roundToInt(), box.right.roundToInt(), box.bottom.roundToInt(),
                    )
                },
                { fingerDown.run() },
            ) {
                // A tap on the chart sounds as a view's click does.
                playSoundEffect(SoundEffectConstants.CLICK)
                click.run()
                true
            }
            KitSpaced(explanation, EXPLANATION_SP.sp, muted)
        }
    }

    private companion object {
        const val GAP_DP = 6
        const val CHART_DP = 220
        const val EXPLANATION_SP = 11
    }
}
