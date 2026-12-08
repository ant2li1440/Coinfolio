package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitSpoken
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.kit.kitViewSize
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.function.BooleanSupplier
import kotlin.math.ceil

/** The display currency's [code], shown beside «Стоимость портфеля»; a tap runs [next], which switches it. */
class CurrencyLook(val code: String, val next: Runnable)

/**
 * The result for all time under the portfolio's value, worked out by HomeSummary: the [change] in percent with its
 * arrow and the [absolute] amount, in their colours as shown ([tone] and [muted]); the change on a pill of
 * [surface], or on none when null.
 */
class ResultLook(val change: String, val absolute: String, val tone: Int, val muted: Int, val surface: Int?)

/** The lines over and under the portfolio's value on the home page, drawn by Compose. */
object HomeValue {
    /** «Стоимость портфеля» and the display currency, which switches to the next one on a tap. */
    @JvmStatic
    fun label(context: Context, look: CurrencyLook, colors: KitColors, motion: BooleanSupplier): View =
        ComposeView(context).apply { setContent { ValueLabel(look, colors, motion) } }

    /** The result for all time: the change on its pill, then the amount. */
    @JvmStatic
    fun result(context: Context, look: ResultLook): View =
        ComposeView(context).apply { setContent { Result(look) } }
}

private const val CURRENCY_SIDES_DP = 10
private const val CURRENCY_ENDS_DP = 6
private const val RESULT_SP = 13
private const val PILL_SIDES_DP = 10
private const val PILL_ENDS_DP = 4
private const val PILL_CORNER_DP = 14
private const val AMOUNT_START_DP = 10

/**
 * The two overlines side by side, centred on each other, as wide as themselves. When they do not fit on the line
 * (with the system's type made large), the label gives way: the currency is laid out whole first, and the label
 * breaks between its words in the room left.
 */
@Composable
private fun ValueLabel(look: CurrencyLook, colors: KitColors, motion: BooleanSupplier) {
    Row(verticalAlignment = KitCenterVertically) {
        KitOverline("Стоимость портфеля", colors.muted, Modifier.weight(1f, fill = false), wrapped = true)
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
    val spoken = kitSpoken("Валюта отображения: " + look.code + ". Сменить")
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

/**
 * As the row of Views was: the change in semi-bold 13sp, 10dp aside and 4dp above and below, on its pill with
 * corners of 14dp; then, 10dp on, the amount in 13sp, as wide as itself or, too long, over as many lines as it
 * takes in the room left; the two centred on each other. The 13sp as TextView made them in pixels (kitViewSize):
 * with the system's type made larger, Compose grows them a little more on Androids before 14.
 */
@Composable
private fun Result(look: ResultLook) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = KitCenterVertically) {
        val bold = kitType(kitViewSize(RESULT_SP), bold = true)
        val corner = with(LocalDensity.current) { kitPixels(PILL_CORNER_DP).toPx() }
        val pill = look.surface?.let { Modifier.surface(it, corner) } ?: Modifier
        val change = pill
            .padding(horizontal = kitPixels(PILL_SIDES_DP), vertical = kitPixels(PILL_ENDS_DP))
            .widthIn(max = textWidth(look.change, bold))
        KitLabel(look.change, bold, look.tone, change)
        val plain = kitType(kitViewSize(RESULT_SP))
        val amount = Modifier
            .weight(1f, fill = false)
            .padding(start = kitPixels(AMOUNT_START_DP))
            .widthIn(max = textWidth(look.absolute, plain))
        KitLabel(look.absolute, plain, look.muted, amount)
    }
}

/**
 * A fill of [color] with corners of [corner] pixels, drawn as ViewKit.lightSurface's GradientDrawable draws it: a
 * round rectangle painted by a gradient from the colour to itself. (Compose's own rounded fill smooths the corners a
 * shade differently.)
 */
private fun Modifier.surface(color: Int, corner: Float) = drawBehind {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val colors = intArrayOf(color, color)
    paint.shader = LinearGradient(0f, 0f, size.width, size.height, colors, null, Shader.TileMode.CLAMP)
    paint.color = android.graphics.Color.BLACK // the gradient gives the colour; black only makes it opaque
    drawContext.canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, corner, corner, paint)
}

/**
 * The width a wrap_content TextView gave [text] in [style] on one line: its line's width rounded up to a whole
 * pixel, after the translation KitLabel makes.
 */
@Composable
private fun textWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val shown = I18n.tr(text) ?: text
    val pixels = remember(shown, style, measurer) { ceil(measurer.measure(shown, style).getLineRight(0)).toInt() }
    return with(LocalDensity.current) { pixels.toDp() }
}
