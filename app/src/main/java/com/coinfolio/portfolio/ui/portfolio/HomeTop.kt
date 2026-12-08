package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/** The top of the home page as HomeSummary works it out: the [brand] row and the portfolio's value ([balance]). */
class HomeTopLook(val brand: BrandLook, val balance: BalanceLook)

/** The brand row and, under it, the portfolio's value at the top of the home page, drawn by Compose as one view. */
object HomeTop {
    /** The tag of the brand row (Modifier.testTag), for tests to find it in the view. */
    const val BRAND_TAG = "home-brand"

    /** The tag of the portfolio's value (Modifier.testTag), for tests to find it in the view. */
    const val BALANCE_TAG = "home-balance"

    @JvmStatic
    fun view(context: Context, look: HomeTopLook, actions: BalanceActions, colors: KitColors, motion: BooleanSupplier):
        View = ComposeView(context).apply { setContent { Top(look, actions, colors, motion) } }
}

private const val GAP_DP = 14

/** As the column of Views was: the brand row, 14dp of room, then the portfolio's value, all the width. */
@Composable
private fun Top(look: HomeTopLook, actions: BalanceActions, colors: KitColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth()) {
        HomeBrandRow(look.brand, colors, motion, Modifier.testTag(HomeTop.BRAND_TAG))
        Spacer(Modifier.height(kitPixels(GAP_DP)))
        HomeBalanceBlock(look.balance, actions, colors, motion, Modifier.testTag(HomeTop.BALANCE_TAG))
    }
}
