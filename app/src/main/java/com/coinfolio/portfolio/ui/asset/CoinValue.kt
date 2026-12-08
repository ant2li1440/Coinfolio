package com.coinfolio.portfolio.ui.asset

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import com.coinfolio.portfolio.ui.kit.KitAmount
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitResult
import com.coinfolio.portfolio.ui.kit.KitResultLook
import com.coinfolio.portfolio.ui.kit.kitPixels

/**
 * The value of the position on a coin's page, worked out by CoinPage: the [amount] (or what stands for it: hidden,
 * loading, no price) in [ink] as shown, and the [result] for all time under it.
 */
class CoinValueLook(val amount: String, val ink: Int, val result: KitResultLook)

/** «Стоимость позиции», the amount and the result for all time on a coin's page, drawn by Compose. */
object CoinValue {
    @JvmStatic
    fun view(context: Context, look: CoinValueLook, colors: KitColors): View =
        ComposeView(context).apply { setContent { Value(look, colors) } }
}

/** The tag of the value (Modifier.testTag), for tests to find it on the page. */
const val COIN_VALUE_TAG = "coin.value"

private const val AMOUNT_SP = 36
private const val AMOUNT_DP = 60

/**
 * As the Views were, one under another: the overline; the amount, a 36sp figure as large as fits on one line from
 * 46sp down to 20sp, at the top of its 60dp (KitAmount); the result (KitResult).
 */
@Composable
private fun Value(look: CoinValueLook, colors: KitColors) {
    Column(Modifier.fillMaxWidth().testTag(COIN_VALUE_TAG)) {
        KitOverline("Стоимость позиции", colors.muted)
        val room = Modifier.fillMaxWidth().height(kitPixels(AMOUNT_DP))
        KitAmount(look.amount, AMOUNT_SP, look.ink, room, Alignment.TopStart)
        KitResult(look.result)
    }
}
