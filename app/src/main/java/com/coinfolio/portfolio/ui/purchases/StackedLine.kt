package com.coinfolio.portfolio.ui.purchases

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.kit.KitOneLine
import kotlin.math.max

/*
 * A purchase in two lines when the system's type is large: four columns side by side leave each figure shrunk
 * to its own size, unlike its neighbours', and almost touching them («$0,09 12 000»).
 */

/**
 * Whether the purchases (and the labels over them) go in two lines each: the coin and the sum put in, then the
 * date and the price times the quantity. From 150% of the system's type; below that the four columns fit.
 */
@Composable
internal fun purchasesStacked(): Boolean = LocalDensity.current.fontScale >= STACKED_FROM

/** [line] in two lines, taking the rest of the row. */
@Composable
internal fun RowScope.StackedCells(line: PurchaseLine, c: PurchasesColors) {
    Column(Modifier.weight(1f).padding(horizontal = 2.dp, vertical = 6.dp)) {
        Ends(
            { KitOneLine(line.symbol, VogueType.text(14.sp, FontWeight.SemiBold), c.text) },
            { KitOneLine(line.invested, VogueType.text(13.sp), c.text) },
        )
        Ends(
            { KitOneLine(line.date, VogueType.text(12.sp), c.muted) },
            { KitOneLine("${line.price} × ${line.quantity}", VogueType.text(12.sp), c.muted) },
        )
    }
}

/**
 * [left] at the start of a line and [right] at its end, centred in its height. When the two do not fit side by
 * side, each gets a share of the width as wide as itself is against the other, so that both shrink alike.
 */
@Composable
internal fun Ends(left: @Composable () -> Unit, right: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout({ left(); right() }, modifier.fillMaxWidth()) { (start, end), constraints ->
        val room = max(0, constraints.maxWidth - GAP.dp.roundToPx())
        val startWidth = start.maxIntrinsicWidth(constraints.maxHeight)
        val endWidth = end.maxIntrinsicWidth(constraints.maxHeight)
        val startRoom = when {
            startWidth + endWidth <= room -> startWidth
            else -> (room.toLong() * startWidth / max(1, startWidth + endWidth)).toInt()
        }
        val endRoom = if (startWidth + endWidth <= room) endWidth else room - startRoom
        val first = start.measure(Constraints(maxWidth = startRoom))
        val second = end.measure(Constraints(maxWidth = endRoom))
        val height = max(first.height, second.height)
        layout(constraints.maxWidth, height) {
            first.placeRelative(0, (height - first.height) / 2)
            second.placeRelative(constraints.maxWidth - second.width, (height - second.height) / 2)
        }
    }
}

/** From this share of the system's type, a purchase takes two lines. */
private const val STACKED_FROM = 1.5f

/** Space kept between the two texts of a line (dp). */
private const val GAP = 8
