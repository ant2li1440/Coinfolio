package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitEye
import com.coinfolio.portfolio.ui.kit.KitResult
import com.coinfolio.portfolio.ui.kit.KitResultLook
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitSpoken
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier

/** How the portfolio's value comes on screen: as it is, entering (the first one shown) or pulsing (a changed one). */
enum class AmountMotion { STILL, ENTERS, CHANGES }

/**
 * The portfolio's value at the top of the home page, as HomeSummary works it out: «Стоимость портфеля» with the
 * display [currency], the [amount], what a screen reader hears of the amount ([spoken]), the [result] for all time,
 * and under them the [warning] in [warningInk] (none when null).
 */
class BalanceLook(
    val currency: CurrencyLook,
    val amount: AmountLook,
    val spoken: String,
    val result: KitResultLook,
    val warning: String?,
    val warningInk: Int,
)

/** What the value does: the amount [opens] the value's history and comes on screen [moving]; the [eye] beside it. */
class BalanceActions(val opens: Runnable, val moving: AmountMotion, val eye: HeadingEye)

/** The portfolio's value at the top of the home page, drawn by Compose as one view. */
object HomeBalance {
    @JvmStatic
    fun view(context: Context, look: BalanceLook, actions: BalanceActions, colors: KitColors, motion: BooleanSupplier):
        View = ComposeView(context).apply { setContent { Balance(look, actions, colors, motion) } }
}

private const val ENDS_DP = 4
private const val LINE_DP = 62
private const val WARNING_SP = 12

/**
 * As the Views were, one under another, 4dp of room above and below: the label; the amount, 62dp high, with the
 * compact eye (48dp) at its end, centred on its line; the result; the warning (KitSpaced, as ViewKit.addNote).
 */
@Composable
private fun Balance(look: BalanceLook, actions: BalanceActions, colors: KitColors, motion: BooleanSupplier) {
    Column(Modifier.fillMaxWidth().padding(vertical = kitPixels(ENDS_DP))) {
        ValueLabel(look.currency, colors, motion)
        Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
            Amount(look, actions, motion, Modifier.weight(1f).height(kitPixels(LINE_DP)))
            KitEye(actions.eye.look, motion) { actions.eye.toggle.run() }
        }
        KitResult(look.result)
        look.warning?.let { KitSpaced(it, WARNING_SP.sp, look.warningInk) }
    }
}

/** AuroraMotion's easing: quick at first, then slowing down. */
private val Ease = CubicBezierEasing(a = .2f, b = 0f, c = 0f, d = 1f)

/**
 * How the amount comes on screen, as AuroraMotion.reveal moved its View: from [alpha] and [offsetDp] down to where
 * it stays, in [millis].
 */
private class Reveal(val alpha: Float, val offsetDp: Float, val millis: Int)

/** As the amount's View entered (4dp lower, 255 ms) and pulsed when it changed (no move, 320 ms). */
private val Enters = Reveal(alpha = .72f, offsetDp = 4f, millis = 255)
private val Changes = Reveal(alpha = .62f, offsetDp = 0f, millis = 320)

/**
 * The amount (AmountText): a tap opens the value's history and a screen reader hears [BalanceLook.spoken]. Held, it
 * shrinks a little; the first amount shown enters and a changed one pulses, as AuroraMotion moved its View; both only
 * while the app's [motion] is on.
 */
@Composable
private fun Amount(look: BalanceLook, actions: BalanceActions, motion: BooleanSupplier, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val reveal = remember {
        when (actions.moving) {
            AmountMotion.ENTERS -> Enters
            AmountMotion.CHANGES -> Changes
            AmountMotion.STILL -> null
        }?.takeIf { motion.asBoolean }
    }
    val shown = remember { Animatable(if (reveal == null) 1f else 0f) }
    LaunchedEffect(reveal) { reveal?.let { shown.animateTo(1f, tween(it.millis, easing = Ease)) } }
    val spoken = kitSpoken(look.spoken)
    val moved = modifier
        .graphicsLayer {
            val left = 1f - shown.value
            reveal?.let {
                alpha = 1f - (1f - it.alpha) * left
                translationY = it.offsetDp * density * left
            }
            scaleX = scale
            scaleY = scale
        }
        .clickable(interaction, indication = null) { actions.opens.run() }
        .semantics { contentDescription = spoken }
    Box(moved) { AmountText(look.amount) }
}
