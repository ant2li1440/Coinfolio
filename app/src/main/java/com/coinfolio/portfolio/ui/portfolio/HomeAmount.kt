package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.ui.kit.kitFittedSize
import com.coinfolio.portfolio.ui.kit.kitType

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
private const val SMALLEST_SP = 20
private const val LARGEST_SP = 46

/** TextView's Gravity.CENTER_VERTICAL: at the start, an odd pixel of free height below. */
private val StartCenterVertically = Alignment { size, space, _ -> IntOffset(0, (space.height - size.height) / 2) }

/**
 * As the TextView was: the type ViewKit.text gave a 37sp figure (or a 19sp text), then sized by auto-size from 46sp
 * down to 20sp to the largest at which it is whole on one line in the room it has; centred in the room's height.
 * One line, not more: allowed two, a very long amount would rather break mid-number at a larger size. Too long even
 * at 20sp, only its first line shows, as the TextView's did.
 */
@Composable
private fun Amount(look: AmountLook) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = StartCenterVertically) {
        val style = kitType((if (look.plain) PLAIN_SP else FIGURE_SP).sp)
        val shown = I18n.tr(look.amount) ?: look.amount
        val size = kitFittedSize(shown, style, SMALLEST_SP, LARGEST_SP, constraints)
        Text(shown, color = Color(look.ink), maxLines = 1, style = style.copy(fontSize = size))
    }
}
