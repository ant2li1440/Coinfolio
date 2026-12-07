package com.coinfolio.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.kitLineScaled
import com.coinfolio.portfolio.ui.kit.kitType

/**
 * What a history chart says above itself about the date picked on it, drawn by Compose as ChartPanel drew it with
 * TextViews: the date ([stamp], beside the calendar), the chart's figure in its colour ([value]) and the facts of
 * the date ([facts]). The chart tells it each date picked, also from the background of a page that is gone, so a
 * change is written in its own snapshot and applied at once (as KitLiveNote's).
 */
class ChartReadout(context: Context, private val muted: Int, ink: Int) {
    private val date = mutableStateOf("")
    private val figure = mutableStateOf("")
    private val tone = mutableIntStateOf(ink)
    private val lines = mutableStateOf("")

    /** The moment of the point picked last (epoch ms), or null before any: the calendar opens on its day. */
    var at: Long? = null

    /** The date, 12sp semi-bold, centred in the height its row gives it. */
    val stamp: View = ComposeView(context).apply {
        setContent {
            Row(Modifier.fillMaxSize(), verticalAlignment = KitCenterVertically) {
                KitLabel(date.value, kitType(STAMP.sp, bold = true), muted)
            }
        }
    }

    /** The chart's figure for the date, in Cormorant. */
    val value: View = ComposeView(context).apply {
        setContent { KitLabel(figure.value, kitType(VALUE.sp, bold = true), tone.intValue) }
    }

    /** The facts of the date, one to a line, with a little more air between lines. */
    val facts: View = ComposeView(context).apply {
        setContent { KitLabel(lines.value, kitLineScaled(kitType(FACTS.sp), SPACING), muted) }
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
        const val STAMP = 12
        const val VALUE = 20
        const val FACTS = 12
        const val SPACING = 1.15f
    }
}
