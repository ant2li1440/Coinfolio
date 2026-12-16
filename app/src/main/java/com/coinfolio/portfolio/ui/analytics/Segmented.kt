package com.coinfolio.portfolio.ui.analytics

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.kit.KitOneLine

/**
 * A switch of [options] side by side, [current] marked. When the system's type is so large that a label no longer
 * fits its share of one row, the options take two to a row, so that they stay large rather than shrink.
 */
@Composable
internal fun Segmented(options: List<String>, current: Int, p: AuroraTheme.Palette, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(p.raised))) {
        val measurer = rememberTextMeasurer()
        val widest = options.maxOf { measurer.measure(it, VogueType.text(12.sp, FontWeight.SemiBold)).size.width }
        val inOneRow = with(LocalDensity.current) { widest <= (maxWidth / options.size).toPx() }
        val columns = if (inOneRow) options.size else (options.size + 1) / 2
        val rows = (options.size + columns - 1) / columns
        val cell = maxWidth / columns
        val stiff = spring<Dp>(dampingRatio = .85f, stiffness = 600f)
        val x by animateDpAsState(cell * (current % columns), stiff, label = "segment")
        val y by animateDpAsState(ROW * (current / columns), stiff, label = "segment row")
        Box(Modifier.offset(x = x, y = y).width(cell).height(ROW).padding(3.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(p.accent)))
        Column(Modifier.fillMaxWidth()) {
            for (row in 0 until rows) {
                Row(Modifier.fillMaxWidth().height(ROW)) {
                    for (i in row * columns until minOf(options.size, (row + 1) * columns)) {
                        Option(options[i], i == current, p, Modifier.weight(1f)) { onSelect(i) }
                    }
                    // A last row with fewer options keeps them as wide as the others.
                    if (row == rows - 1) repeat(rows * columns - options.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Option(label: String, chosen: Boolean, p: AuroraTheme.Palette, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxHeight().clickable(onClick = onClick)
            .semantics { selected = chosen; contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val weight = if (chosen) FontWeight.SemiBold else FontWeight.Medium
        // Shrunk rather than cut if even half the row is too narrow.
        KitOneLine(label, VogueType.text(12.sp, weight), if (chosen) p.primaryText else p.muted)
    }
}

/** A row of options. */
private val ROW = 40.dp
