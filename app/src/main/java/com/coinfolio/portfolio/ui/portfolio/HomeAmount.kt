package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import com.coinfolio.portfolio.ui.kit.KitAmount

/**
 * The portfolio's value as HomeSummary works it out: the [amount] (or what stands for it: hidden, loading, no full
 * valuation) in [ink] as shown; in the interface's type when [plain], else in the figures' type.
 */
class AmountLook(val amount: String, val plain: Boolean, val ink: Int)

/**
 * The portfolio's value at the top of the home page, drawn by Compose. Only the text: what the value does (its
 * description, its tap, its press and its motion) stays with the View this gives, as it was with the TextView.
 */
object HomeAmount {
    @JvmStatic
    fun view(context: Context, look: AmountLook): View = ComposeView(context).apply { setContent { Amount(look) } }
}

private const val FIGURE_SP = 37
private const val PLAIN_SP = 19

/** TextView's Gravity.CENTER_VERTICAL: at the start, an odd pixel of free height below. */
private val StartCenterVertically = Alignment { size, space, _ -> IntOffset(0, (space.height - size.height) / 2) }

/**
 * As the TextView was: a 37sp figure (or a 19sp text) as large as fits on one line, from 46sp down to 20sp
 * (KitAmount), centred in the room's height.
 */
@Composable
private fun Amount(look: AmountLook) {
    val sp = if (look.plain) PLAIN_SP else FIGURE_SP
    KitAmount(look.amount, sp, look.ink, Modifier.fillMaxSize(), StartCenterVertically)
}
