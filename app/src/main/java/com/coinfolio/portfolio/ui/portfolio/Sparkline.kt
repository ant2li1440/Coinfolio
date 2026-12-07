@file:JvmName("Sparklines")

package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.domain.BalanceHistory

private const val DAY_MILLIS = 86_400_000L

/** The sparkline's tag, by which tests find it among what a row draws. */
const val SPARKLINE_TAG = "sparkline"

/** Under the line the shading starts this opaque (0x66 of 0xff) and fades to nothing at the bottom. */
private const val SHADE_ALPHA = 0x66 / 255f
private val STROKE = 1.7.dp
private val INSET = 2.dp

/**
 * The compact 30-day sparkline of a home row, from the latest observation of each UTC day. Missing
 * days break the line and its shading; it is drawn in the gain colour when the history rose, the
 * loss colour when it fell, and the muted colour when it ended where it began.
 */
@Composable
fun Sparkline(records: List<BalanceHistory.Record>, palette: AuroraTheme.Palette, modifier: Modifier = Modifier) {
    val observations = remember(records) { BalanceHistory.normalize(records) }
    val color = Color(sparklineColor(observations, palette))
    Canvas(modifier.testTag(SPARKLINE_TAG)) {
        val inset = INSET.toPx()
        val runs = sparklineRuns(observations, size, inset)
        if (runs.isNotEmpty()) {
            val bottom = size.height - inset
            val shade = Brush.verticalGradient(
                listOf(color.copy(alpha = SHADE_ALPHA), color.copy(alpha = 0f)),
                startY = 0f,
                endY = bottom,
            )
            for (run in runs) drawPath(shading(run, bottom), shade)
            drawPath(line(runs), color, style = Stroke(STROKE.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The sparkline as a view for a row built of Views (PortfolioRows); a screen reader skips it. */
fun sparklineView(context: Context, records: List<BalanceHistory.Record>): View = ComposeView(context).apply {
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    isFocusable = false
    val palette = AuroraTheme.palette(context)
    setContent { Sparkline(records, palette, Modifier.fillMaxSize()) }
}

/** Up, down or flat from the first observation to the last. */
internal fun sparklineColor(observations: List<BalanceHistory.Record>, palette: AuroraTheme.Palette): Int {
    val first = observations.firstOrNull()?.totalValue ?: 0.0
    val last = observations.lastOrNull()?.totalValue ?: 0.0
    return when {
        last > first -> palette.positiveText
        last < first -> palette.negativeText
        else -> palette.muted
    }
}

/**
 * The unbroken runs of the sparkline in a drawing of [size] with [inset] on every side: each run
 * joins observations of consecutive days, and a missing day starts the next one. Time runs left to
 * right, the highest value is at the top; a flat history lies across the middle. Empty when there
 * is nothing to draw: fewer than two days, or no room.
 */
internal fun sparklineRuns(observations: List<BalanceHistory.Record>, size: Size, inset: Float): List<List<Offset>> {
    val days = observations.map { Math.floorDiv(it.at, DAY_MILLIS) }
    val drawable = observations.size >= 2 && size.width > inset * 2 && size.height > inset * 2 &&
        days.first() != days.last()
    if (!drawable) return emptyList()
    val maximum = observations.maxOf { it.totalValue }
    val range = maximum - observations.minOf { it.totalValue }
    val width = size.width - inset * 2
    val height = size.height - inset * 2
    val span = (days.last() - days.first()).toDouble()
    val runs = mutableListOf<MutableList<Offset>>()
    observations.forEachIndexed { index, record ->
        val x = inset + ((days[index] - days.first()) / span).toFloat() * width
        val drop = if (range == 0.0) 0f else ((maximum - record.totalValue) / range).toFloat()
        val y = if (range == 0.0) size.height / 2f else inset + drop * height
        val point = Offset(x, y)
        if (index > 0 && days[index] == days[index - 1] + 1) runs.last() += point else runs += mutableListOf(point)
    }
    return runs.filter { it.size >= 2 }
}

/** The area between a run and the bottom of the drawing. */
private fun shading(run: List<Offset>, bottom: Float) = Path().apply {
    moveTo(run.first().x, bottom)
    for (point in run) lineTo(point.x, point.y)
    lineTo(run.last().x, bottom)
    close()
}

/** Every run as one stroke. */
private fun line(runs: List<List<Offset>>) = Path().apply {
    for (run in runs) {
        moveTo(run.first().x, run.first().y)
        for (point in run.drop(1)) lineTo(point.x, point.y)
    }
}
