package com.coinfolio.portfolio.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.fromStart
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The risk scale: three zones (calm, middle, risky), a 3dp track and a 5dp marker at the score. */
private const val MIDDLE_FROM = .3f
private const val RISKY_FROM = .6f
private const val TRACK_DP = 3
private const val ZONE_GAP_DP = 2
private const val MARKER_DP = 5
private const val MARKER_HOLE_DP = 2
private const val ZONE_ALPHA_DARK = 110
private const val ZONE_ALPHA_LIGHT = 90
private const val OPAQUE = 255f
private const val FULL_SCORE = 100f

/** A thin three-zone scale with a marker at the risk score. */
@Composable
internal fun RiskScale(score: Int, c: InsightsColors, modifier: Modifier) {
    val description = appText(R.string.risk_score_said, score)
    Canvas(modifier.semantics { contentDescription = description }) { fromStart { risk(score, c) } }
}

private fun DrawScope.risk(score: Int, c: InsightsColors) {
    fun px(dp: Int) = (dp * density).roundToInt().toFloat()
    val w = size.width
    val y = size.height / 2f
    val t = max(2f, px(TRACK_DP))
    val zones = intArrayOf(c.positive, c.gold, c.negative)
    val bounds = floatArrayOf(0f, MIDDLE_FROM, RISKY_FROM, 1f)
    val alpha = (if (c.dark) ZONE_ALPHA_DARK else ZONE_ALPHA_LIGHT) / OPAQUE
    for (i in zones.indices) {
        val from = w * bounds[i] + if (i == 0) 0f else px(ZONE_GAP_DP)
        val to = w * bounds[i + 1]
        drawRoundRect(
            Color(zones[i]).copy(alpha = alpha),
            topLeft = Offset(from, y - t / 2),
            size = Size(to - from, t),
            cornerRadius = CornerRadius(t / 2, t / 2),
        )
    }
    val x = max(px(MARKER_DP), min(w - px(MARKER_DP), w * score / FULL_SCORE))
    drawCircle(Color(c.ink), px(MARKER_DP), Offset(x, y))
    drawCircle(Color(c.page), px(MARKER_HOLE_DP), Offset(x, y))
}
