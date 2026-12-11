package com.coinfolio.portfolio.ui.portfolio

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier

/** The display currency's [code], shown beside «Стоимость портфеля»; a tap runs [next], which switches it. */
class CurrencyLook(val code: String, val next: Runnable)

private const val CURRENCY_SIDES_DP = 10
private const val CURRENCY_ENDS_DP = 6

/**
 * «Стоимость портфеля» over the portfolio's value (HomeBalanceBlock) and the display currency, which switches to the
 * next one on a tap: the two overlines side by side, centred on each other, as wide as themselves. When they do not
 * fit on the line (with the system's type made large), the label gives way: the currency is laid out whole first,
 * and the label breaks between its words in the room left.
 */
@Composable
internal fun ValueLabel(look: CurrencyLook, colors: KitColors, motion: BooleanSupplier) {
    Row(verticalAlignment = KitCenterVertically) {
        KitOverline(appText(R.string.portfolio_value), colors.muted, Modifier.weight(1f, fill = false), wrapped = true)
        Currency(look, colors, motion)
    }
}

/**
 * The display currency and its arrow in accent capitals, 10dp aside and 6dp above and below. Held, it shrinks a
 * little (AuroraMotion.press); tapped, it ticks and switches; a screen reader says what it is and that it changes.
 */
@Composable
private fun Currency(look: CurrencyLook, colors: KitColors, motion: BooleanSupplier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val view = LocalView.current
    val spoken = appText(R.string.display_currency_change, look.code)
    val held = Modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(interaction, indication = null) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            look.next.run()
        }
        .semantics { contentDescription = spoken }
        .padding(horizontal = kitPixels(CURRENCY_SIDES_DP), vertical = kitPixels(CURRENCY_ENDS_DP))
    KitOverline(look.code + " ▾", colors.accent, held, wrapped = true)
}
