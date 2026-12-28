package com.coinfolio.portfolio.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.max

/*
 * Rows and columns of a part drawn by Compose that was a LinearLayout, laid out as LinearLayout laid out its Views to
 * the pixel: a share of a row's width cut to whole pixels in turn, a child centred in a row's height with the odd
 * pixel below it.
 */

/**
 * How a child of a [KitLinearRow] takes its width: [fixed] pixels (a View with a width of its own), or, when [weight]
 * is above 0, its share of what is left (a View 0 wide with a layout weight); [gap] pixels before it (its left margin).
 */
class LinearShare(val fixed: Int, val weight: Float, val gap: Int) {
    companion object {
        /** A child [pixels] wide. */
        fun fixed(pixels: Int) = LinearShare(pixels, 0f, 0)

        /** A child with the share [weight] of what is left, [gap] pixels after the child before it. */
        fun weight(weight: Float, gap: Int = 0) = LinearShare(0, weight, gap)
    }
}

/**
 * Children side by side, as a horizontal LinearLayout (Gravity.CENTER_VERTICAL) lays them out: each as wide as its
 * [shares] says, the weighted ones sharing what the others and the gaps leave, each in turn its share cut to whole
 * pixels (in floats, as LinearLayout works it out), so the last takes what is left; each centred in the row's height,
 * the odd pixel below it. The row is as high as its highest child, at least [least] pixels (its minimum height less its
 * padding, which [modifier] adds).
 */
@Composable
fun KitLinearRow(shares: List<LinearShare>, modifier: Modifier, least: Int = 0, content: @Composable () -> Unit) {
    Layout(content, modifier) { children, constraints ->
        val width = constraints.maxWidth
        var excess = width - shares.sumOf { it.fixed + it.gap }
        var weights = 0f
        for (share in shares) weights += share.weight
        val placed = children.mapIndexed { at, child ->
            val share = shares[at]
            val wide = if (share.weight > 0f) {
                val part = (share.weight * excess / weights).toInt()
                excess -= part
                weights -= share.weight
                part
            } else {
                share.fixed
            }
            child.measure(Constraints(wide, wide, 0, constraints.maxHeight))
        }
        val height = max(least, placed.maxOfOrNull { it.height } ?: 0).coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            var x = 0
            placed.forEachIndexed { at, child ->
                x += shares[at].gap
                child.placeRelative(x, (height - child.height) / 2)
                x += child.width
            }
        }
    }
}

/**
 * Children one under another, as a vertical LinearLayout lays out Views as wide as it is (MATCH_PARENT): each exactly
 * as wide as the column, as high as it needs, from the top. A child's margins are its own padding.
 */
@Composable
fun KitLinearColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { children, constraints ->
        val width = constraints.maxWidth
        val placed = children.map { it.measure(Constraints(width, width, 0, Constraints.Infinity)) }
        val height = max(constraints.minHeight, placed.sumOf { it.height })
        layout(width, height) {
            var y = 0
            for (child in placed) {
                child.place(0, y)
                y += child.height
            }
        }
    }
}
