package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.kitViewSize
import java.util.function.BooleanSupplier

/** How the row «Активы» over the coins looks: the title in [ink], the icons of the [search] and [sort] buttons. */
class AssetsHeadingLook(val ink: Int, val search: IconLook, val sort: IconLook)

/** What the row's buttons do: [search] shows or hides the search, [sort] asks how to sort the coins. */
class AssetsHeadingActions(val search: Runnable, val sort: Runnable)

/**
 * The row «Активы» over the coins on the home page, with its search and sort buttons, drawn by Compose as a part of
 * the page.
 */
object AssetsHeading {
    @JvmStatic
    fun part(look: AssetsHeadingLook, actions: AssetsHeadingActions, motion: BooleanSupplier): PagePart =
        object : PagePart {
            @Composable
            override fun Content() = Heading(look, actions, motion)
        }
}

private const val TITLE_SP = 19
private const val BUTTON_DP = 48
private const val GAP_DP = 8

/**
 * As the row of Views was, everything centred on its height: «Активы» in the room the buttons leave, in ViewKit's
 * type for 19sp at the size TextView gave it in pixels (kitViewSize: with larger system type Compose scales sp
 * otherwise before Android 14; the type is chosen by the 19, as the converted size may pass kitType's 20), the
 * search button (48dp square) and, 8dp after it, the sort button.
 */
@Composable
private fun Heading(look: AssetsHeadingLook, actions: AssetsHeadingActions, motion: BooleanSupplier) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        val title = kitType(TITLE_SP.sp).copy(fontSize = kitViewSize(TITLE_SP))
        KitLabel(appText(R.string.assets), title, look.ink, Modifier.weight(1f).semantics { heading() })
        Box(Modifier.size(kitPixels(BUTTON_DP))) {
            KitIconButton(look.search, appText(R.string.search_portfolio), motion) { actions.search.run() }
        }
        Spacer(Modifier.width(kitPixels(GAP_DP)))
        Box(Modifier.size(kitPixels(BUTTON_DP))) {
            KitIconButton(look.sort, appText(R.string.sort_assets), motion) { actions.sort.run() }
        }
    }
}
