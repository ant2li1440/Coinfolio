package com.coinfolio.portfolio.ui.kit

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.LayoutDirection

/** Where something [size] wide begins at the start of a place [space] wide: at its left, or at its right in RTL. */
internal fun startOf(size: Int, space: Int, direction: LayoutDirection): Int =
    if (direction == LayoutDirection.Rtl) space - size else 0

/** The same at the end of the place: at its right, or at its left in RTL. */
internal fun endOf(size: Int, space: Int, direction: LayoutDirection): Int =
    if (direction == LayoutDirection.Rtl) 0 else space - size

/** Draws what [draw] draws from the left to the right as it is, and turned over to begin at the right in RTL. */
internal fun DrawScope.fromStart(draw: DrawScope.() -> Unit) =
    if (layoutDirection == LayoutDirection.Rtl) scale(-1f, 1f, block = draw) else draw()
