package com.coinfolio.portfolio.ui.portfolio

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitLedgerRow
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.pressScale

/** A row of a section on the home page and what tapping it opens. */
class SectionRow(val line: LedgerLine, val open: Runnable)

/**
 * «Проданные монеты», worked out by OtherAssetsScreen: the [link] that opens or folds the list («Показать · 2» or
 * «Свернуть») and what it does, then the coins sold out, [rows] (none while folded).
 */
class SoldCoins(val link: String, val toggle: Runnable, val rows: List<SectionRow>)

/**
 * The sections under the coins on the home page, drawn by Compose as one part of the page: «Проданные монеты»,
 * «Биржи» and «Адреса». The part goes under the coins, or, under a long portfolio's list, is the list's last item.
 */
object HomeSections {
    /**
     * «Проданные монеты» with its link and, opened, the coins, when there are coins sold out ([sold] is not null);
     * then «Биржи» with a row for each connected exchange, when there is one ([exchanges] is not empty); then
     * «Адреса» with a row for each followed address, when there is one ([addresses] is not empty). With none of them
     * it is empty. [press] shrinks what is held.
     */
    @JvmStatic
    fun part(
        sold: SoldCoins?,
        exchanges: List<SectionRow>,
        addresses: List<SectionRow>,
        colors: KitColors,
        press: Boolean,
    ): PagePart = object : PagePart {
        @Composable
        override fun Content() {
            Column(Modifier.fillMaxWidth()) {
                if (sold != null) Sold(sold, colors, press)
                if (exchanges.isNotEmpty()) Rows(R.string.exchanges, exchanges, colors, press)
                if (addresses.isNotEmpty()) Rows(R.string.wallets_title, addresses, colors, press)
            }
        }
    }
}

/** A section's heading is 22dp below what is above it (a View's top margin). */
private const val HEADING_GAP_DP = 22

/** The link's padding: 8dp before it, 10dp above and below, so it is easy to tap. */
private const val LINK_START_DP = 8
private const val LINK_EDGE_DP = 10

@Composable
private fun Sold(sold: SoldCoins, c: KitColors, press: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(top = HEADING_GAP_DP.dp), verticalAlignment = KitCenterVertically) {
            KitLabel(appText(R.string.sold_coins), kitType(19.sp), c.ink, Modifier.weight(1f))
            Link(sold.link, c, press) { sold.toggle.run() }
        }
        for (row in sold.rows) KitLedgerRow(row.line, c, press) { row.open.run() }
    }
}

/**
 * A tappable text in the accent colour, as wide as itself and its padding (a wrap_content TextView): it shrinks a
 * little while held (AuroraMotion.press); a screen reader says its text.
 */
@Composable
private fun Link(text: String, c: KitColors, press: Boolean, tap: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(press, pressed)
    val held = Modifier
        .width(IntrinsicSize.Max)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(interaction, indication = null, onClick = tap)
        .padding(start = LINK_START_DP.dp, top = LINK_EDGE_DP.dp, bottom = LINK_EDGE_DP.dp)
    KitLabel(text, kitType(13.sp, bold = true), c.accent, held)
}

/** A section of rows under its heading [title]: «Биржи» or «Адреса». */
@Composable
private fun Rows(@StringRes title: Int, rows: List<SectionRow>, c: KitColors, press: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        KitLabel(appText(title), kitType(19.sp), c.ink, Modifier.padding(top = HEADING_GAP_DP.dp))
        for (row in rows) KitLedgerRow(row.line, c, press) { row.open.run() }
    }
}
