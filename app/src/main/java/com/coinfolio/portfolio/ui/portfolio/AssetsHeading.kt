package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.KitOneLine
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.kitViewSize
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier
import java.util.function.IntConsumer

/**
 * How the row over the home page's lists looks: the title of the list shown in [ink] over a line of [accent], the
 * other's in [muted]; the icons of the [search] and [sort] buttons.
 */
class AssetsHeadingLook(val ink: Int, val muted: Int, val accent: Int, val search: IconLook, val sort: IconLook)

/**
 * What the row does: [search] shows or hides the search, [sort] asks how to sort the coins, [show] shows the coins
 * ([AssetsHeading.ASSETS]) or the exchanges ([AssetsHeading.EXCHANGES]).
 */
class AssetsHeadingActions(val search: Runnable, val sort: Runnable, val show: IntConsumer)

/**
 * The row over the home page's lists, drawn by Compose as a part of the page: its two tabs, «Активы» (the coins) and
 * «Биржи» (the connected exchanges), and, over the coins, their search and sort buttons.
 */
object AssetsHeading {
    /** The lists the row chooses between, as [AssetsHeadingActions.show] hears them. */
    const val ASSETS = 0
    const val EXCHANGES = 1

    /** The row with «Биржи» chosen when [exchanges], else «Активы». */
    @JvmStatic
    fun part(
        look: AssetsHeadingLook,
        actions: AssetsHeadingActions,
        motion: BooleanSupplier,
        exchanges: Boolean,
    ): PagePart = object : PagePart {
        @Composable
        override fun Content() = Heading(look, actions, motion, exchanges)
    }
}

private const val TITLE_SP = 19
private const val BUTTON_DP = 48
private const val GAP_DP = 8

/**
 * The tabs are this far apart; the line under the chosen one is this thick, this far above the tab's bottom, and a
 * title keeps this much room over and under it, so the line is never drawn over it (dp).
 */
private const val TAB_GAP_DP = 22
private const val LINE_DP = 2
private const val LINE_BOTTOM_DP = 5
private const val TITLE_ROOM_DP = 10

/**
 * Everything centred on the row's height, which is the buttons' (48dp) also where there are none, and more where
 * larger type needs it: the two tabs in the room the buttons leave, each as wide as its title and no wider than its
 * share of that room (by the length of the titles, so both shrink alike when they must), then, over the coins, the
 * search button (48dp square) and, 8dp after it, the sort button.
 */
@Composable
private fun Heading(
    look: AssetsHeadingLook,
    actions: AssetsHeadingActions,
    motion: BooleanSupplier,
    exchanges: Boolean,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = kitPixels(BUTTON_DP)), verticalAlignment = KitCenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = KitCenterVertically) {
            Tab(appText(R.string.assets), !exchanges, look, motion) { actions.show.accept(AssetsHeading.ASSETS) }
            Spacer(Modifier.width(kitPixels(TAB_GAP_DP)))
            Tab(appText(R.string.exchanges), exchanges, look, motion) {
                actions.show.accept(AssetsHeading.EXCHANGES)
            }
        }
        if (!exchanges) {
            Box(Modifier.size(kitPixels(BUTTON_DP))) {
                KitIconButton(look.search, appText(R.string.search_portfolio), motion) { actions.search.run() }
            }
            Spacer(Modifier.width(kitPixels(GAP_DP)))
            Box(Modifier.size(kitPixels(BUTTON_DP))) {
                KitIconButton(look.sort, appText(R.string.sort_assets), motion) { actions.sort.run() }
            }
        }
    }
}

/**
 * A tab of a row, with a share of the row's width by the length of its [title] and no wider than the title: the
 * [title] on one line (shrunk rather than broken or cut, with the system's type made much larger), in
 * ViewKit's type for 19sp at the size TextView gave it in pixels (kitViewSize: with larger system type Compose scales
 * sp otherwise before Android 14; the type is chosen by the 19, as the converted size may pass kitType's 20). The
 * [chosen] one is in ink over an accent line and is the heading of the list under the row; the other is muted, and a
 * tap on it runs [choose]. Held, a tab shrinks a little while [motion] (the app's motion) is on. A screen reader
 * hears a tab by its title, and whether it is chosen.
 */
@Composable
private fun RowScope.Tab(
    title: String,
    chosen: Boolean,
    look: AssetsHeadingLook,
    motion: BooleanSupplier,
    choose: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val line = Color(look.accent)
    val thick = kitPixels(LINE_DP)
    val above = kitPixels(LINE_BOTTOM_DP)
    Box(
        Modifier
            .weight(title.length.toFloat(), fill = false)
            .heightIn(min = kitPixels(BUTTON_DP))
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .selectable(chosen, interaction, indication = null, role = Role.Tab) { if (!chosen) choose() }
            .semantics {
                contentDescription = title
                if (chosen) heading()
            }
            .drawBehind {
                if (!chosen) return@drawBehind
                val top = size.height - above.toPx() - thick.toPx()
                drawRect(line, Offset(0f, top), Size(size.width, thick.toPx()))
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val type = kitType(TITLE_SP.sp).copy(fontSize = kitViewSize(TITLE_SP))
        val room = Modifier.padding(vertical = kitPixels(TITLE_ROOM_DP))
        KitOneLine(title, type, if (chosen) look.ink else look.muted, room)
    }
}
