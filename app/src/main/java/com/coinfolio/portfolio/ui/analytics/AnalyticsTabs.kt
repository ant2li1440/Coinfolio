package com.coinfolio.portfolio.ui.analytics

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitOneLine

/**
 * The tabs of «Аналитика», each a short page instead of a part of one long one: the [OVERVIEW] (the result and its
 * figures), the [DYNAMICS] (the portfolio's history and the profit by month), the [COMPOSITION] (the allocation and
 * where the value is held) and the [COINS] (their contribution to the result and their table).
 */
object AnalyticsTabs {
    const val OVERVIEW = 0
    const val DYNAMICS = 1
    const val COMPOSITION = 2
    const val COINS = 3

    /** The tabs' titles, in their order. */
    internal val TITLES = listOf(
        R.string.analytics_tab_overview,
        R.string.analytics_tab_dynamics,
        R.string.analytics_tab_composition,
        R.string.analytics_tab_coins,
    )
}

/**
 * The row of the page's tabs over a line as wide as the page: each tab as wide as its title, and no wider than its
 * share of the row by the length of the titles (so all shrink alike when larger type leaves them no room). The
 * [current] one is in the accent colour over an accent line, the others muted; a tap on another runs [choose].
 */
@Composable
internal fun TabRow(current: Int, p: AuroraTheme.Palette, choose: (Int) -> Unit) {
    val line = Color(p.border)
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).drawBehind {
            val thick = RULE.toPx()
            drawRect(line, Offset(0f, size.height - thick), Size(size.width, thick))
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnalyticsTabs.TITLES.forEachIndexed { index, title ->
            if (index > 0) Spacer(Modifier.width(GAP))
            Tab(appText(title), index == current, p) { choose(index) }
        }
    }
}

/** A tab of the row: 48dp high to be tapped, said by its [title] and whether it is [chosen]. */
@Composable
private fun RowScope.Tab(title: String, chosen: Boolean, p: AuroraTheme.Palette, choose: () -> Unit) {
    val accent = Color(p.accent)
    Box(
        Modifier
            .weight(title.length.toFloat(), fill = false)
            .heightIn(min = HEIGHT)
            .selectable(chosen, remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                if (!chosen) choose()
            }
            .semantics { contentDescription = title }
            .drawBehind {
                if (chosen) drawRect(accent, Offset(0f, size.height - MARK.toPx()), Size(size.width, MARK.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        val weight = if (chosen) FontWeight.SemiBold else FontWeight.Medium
        KitOneLine(title, VogueType.text(14.sp, weight), if (chosen) p.accent else p.muted)
    }
}

private val HEIGHT = 48.dp
private val GAP = 20.dp
private val MARK = 2.5.dp
private val RULE = 0.75.dp
