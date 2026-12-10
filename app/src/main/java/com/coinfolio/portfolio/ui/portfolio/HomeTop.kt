package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import com.coinfolio.portfolio.HeroArt
import com.coinfolio.portfolio.HeroArtPicture
import com.coinfolio.portfolio.ui.kit.EdgeToEdge
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/**
 * The picture behind the top of the home page: [hero] veiled in the [page] colour, all the width of the page. The
 * view reaches over the page's margins to draw it there — [left], [right] and [top], in pixels — and keeps the brand
 * and the value within them.
 */
class HomeTopArt(val hero: HeroArt.Hero, val page: Int, val left: Int, val right: Int, val top: Int)

/**
 * The top of the home page as HomeSummary works it out: the [brand] row and the portfolio's value ([balance]), over
 * the [art] (none when null).
 */
class HomeTopLook(val brand: BrandLook, val balance: BalanceLook, val art: HomeTopArt?)

/**
 * The brand row and, under it, the portfolio's value at the top of the home page, over the full-width picture, drawn
 * by Compose as one view.
 */
object HomeTop {
    /** The tag of the brand row (Modifier.testTag), for tests to find it in the view. */
    const val BRAND_TAG = "home-brand"

    /** The tag of the portfolio's value (Modifier.testTag), for tests to find it in the view. */
    const val BALANCE_TAG = "home-balance"

    /** The top as a part of the page: over the column's margins when it has a picture ([EdgeToEdge]). */
    @JvmStatic
    fun part(look: HomeTopLook, actions: BalanceActions, colors: KitColors, motion: BooleanSupplier): PagePart {
        if (look.art == null) {
            return object : PagePart {
                @Composable
                override fun Content() = Top(look, actions, colors, motion)
            }
        }
        return object : EdgeToEdge {
            @Composable
            override fun Content() = Top(look, actions, colors, motion)
        }
    }
}

private const val GAP_DP = 14

/**
 * As the Views were: the brand row, 14dp of room, then the portfolio's value, all the width; behind them the picture,
 * as high as they are (as the frame of Views laid it, the picture never makes the header higher), reaching over the
 * page's margins.
 */
@Composable
private fun Top(look: HomeTopLook, actions: BalanceActions, colors: KitColors, motion: BooleanSupplier) {
    val art = look.art
    val margins = if (art == null) {
        Modifier
    } else {
        with(LocalDensity.current) {
            Modifier.absolutePadding(left = art.left.toDp(), top = art.top.toDp(), right = art.right.toDp())
        }
    }
    Box(Modifier.fillMaxWidth()) {
        if (art != null) HeroArtPicture(art.hero, art.page, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().then(margins)) {
            HomeBrandRow(look.brand, colors, motion, Modifier.testTag(HomeTop.BRAND_TAG))
            Spacer(Modifier.height(kitPixels(GAP_DP)))
            HomeBalanceBlock(look.balance, actions, colors, motion, Modifier.testTag(HomeTop.BALANCE_TAG))
        }
    }
}
