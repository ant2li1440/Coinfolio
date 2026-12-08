package com.coinfolio.portfolio.ui.asset

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.kitPixels
import java.util.function.BooleanSupplier

/** «Купить» and «Операция» side by side on a coin's page, drawn by Compose as one view. */
object CoinActions {
    @JvmStatic
    fun view(context: Context, buy: PageAction, more: PageAction, motion: BooleanSupplier): View =
        ComposeView(context).apply { setContent { Actions(buy, more, motion) } }
}

private const val GAP_DP = 10

/**
 * As the row of Views was: two halves with a 10dp gap between them, the gap not part of either half (a
 * LinearLayout margin); each button cut at its edges as the row cut its Views.
 */
@Composable
private fun Actions(buy: PageAction, more: PageAction, motion: BooleanSupplier) {
    Row(Modifier.fillMaxWidth()) {
        KitPageAction(buy, motion, Modifier.weight(1f))
        Spacer(Modifier.width(kitPixels(GAP_DP)))
        KitPageAction(more, motion, Modifier.weight(1f))
    }
}
