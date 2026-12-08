@file:JvmName("Surfaces")

package com.coinfolio.portfolio.ui.kit

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.roundToInt

/** ViewKit's surfaces round their corners by at most this much. */
private const val MAX_CORNER_DP = 14

/** A surface's edge is three quarters of a dp wide, at least a pixel. */
private const val EDGE_DP = .75f

/**
 * ViewKit.lightSurface: a round rectangle filled from [from] at the top start to [to] at the bottom end, its
 * corners [radiusDp] round (at most 14dp) in whole pixels at [density], edged in [stroke] (no edge when 0).
 */
fun kitLightSurface(from: Int, to: Int, stroke: Int, radiusDp: Int, density: Float): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply {
        cornerRadius = Math.round(minOf(radiusDp, MAX_CORNER_DP) * density).toFloat()
        if (stroke != 0) setStroke(maxOf(1, Math.round(density * EDGE_DP)), stroke)
    }

/** [surface] drawn behind the content over the whole of its bounds, as a View draws its background. */
fun Modifier.kitBackground(surface: Drawable): Modifier = drawBehind {
    surface.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
    surface.draw(drawContext.canvas.nativeCanvas)
}
