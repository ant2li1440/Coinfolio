package com.coinfolio.portfolio.ui.portfolio

import android.content.Context
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.I18n
import com.coinfolio.portfolio.VogueTheme
import com.coinfolio.portfolio.ui.kit.IconLook
import com.coinfolio.portfolio.ui.kit.KitCenterVertically
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitIconButton
import com.coinfolio.portfolio.ui.kit.KitOverlineType
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitSpoken
import com.coinfolio.portfolio.ui.kit.pressScale
import java.util.Locale
import java.util.function.BooleanSupplier
import kotlin.math.ceil

/**
 * What the row at the top of the home page shows, worked out by HomeSummary: the open portfolio's [name] as shown
 * (translated, in capitals, without its arrow) and the [spoken] description of the switch, which opens [books];
 * the theme switch for a [dark] page, which runs [theme].
 */
class BrandLook(
    val name: String,
    val spoken: String,
    val dark: Boolean,
    val books: Runnable,
    val theme: Runnable,
)

/** «Coinfolio», the open portfolio's name (tap to switch) and the theme switch, drawn by Compose. */
object HomeBrand {
    @JvmStatic
    fun view(context: Context, look: BrandLook, colors: KitColors, motion: BooleanSupplier): View =
        ComposeView(context).apply { setContent { Brand(look, colors, motion) } }
}

private const val ENDS_DP = 2
private const val LOGO_SP = 28
private const val NAME_START_DP = 10
private const val NAME_END_DP = 6
private const val NAME_ENDS_DP = 12
private const val ARROW = " ▾"
private const val BRAND = "Coinfolio"

/**
 * FrameLayout's Gravity.END | CENTER_VERTICAL: at the end, an odd pixel of free height below (Compose's
 * CenterEnd would put it above).
 */
private val EndCenterVertically = Alignment { size, space, _ ->
    IntOffset(space.width - size.width, (space.height - size.height) / 2)
}

/**
 * As the row of Views was: «Coinfolio» as wide as itself, the name in the room left, at its end, and the theme
 * switch, all centred on each other, 2dp above and below.
 */
@Composable
private fun Brand(look: BrandLook, colors: KitColors, motion: BooleanSupplier) {
    Row(Modifier.fillMaxWidth().padding(vertical = kitPixels(ENDS_DP)), verticalAlignment = KitCenterVertically) {
        val logo = logoType()
        // As wide as the TextView: its letters are spaced too, so Compose would make it a pixel wider.
        Text(BRAND, Modifier.width(textWidth(BRAND, logo)), Color(colors.ink), style = logo)
        Box(Modifier.weight(1f), contentAlignment = EndCenterVertically) { Book(look, colors, motion) }
        val icon = IconLook(if (look.dark) "sun" else "moon", colors.accent, colors.raised)
        val label = if (look.dark) "Включить светлую тему" else "Включить тёмную тему"
        KitIconButton(icon, label, motion) { look.theme.run() }
    }
}

/**
 * The Bodoni logotype as ViewKit gave it: 28sp with lining figures and letters a hundredth of an em closer
 * (ViewKit.applyType for its first size of 27).
 */
@Composable
private fun logoType(): TextStyle {
    val context = LocalContext.current
    val family = remember(context) { FontFamily(VogueTheme.logo(context)) }
    return TextStyle(
        fontFamily = family,
        fontSize = LOGO_SP.sp,
        letterSpacing = (-0.01).em,
        fontFeatureSettings = "lnum",
    )
}

/**
 * The name and its arrow in small accent capitals, 10dp before, 6dp after and 12dp above and below: the name as
 * wide as itself, or, too long for the room, cut with «…» before the arrow. Held, it shrinks a little
 * (AuroraMotion.press); a screen reader says [BrandLook.spoken].
 */
@Composable
private fun Book(look: BrandLook, colors: KitColors, motion: BooleanSupplier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pressScale(motion.asBoolean, pressed)
    val spoken = kitSpoken(look.spoken)
    val held = Modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(interaction, indication = null) { look.books.run() }
        .semantics { contentDescription = spoken }
        .padding(
            start = kitPixels(NAME_START_DP),
            top = kitPixels(NAME_ENDS_DP),
            end = kitPixels(NAME_END_DP),
            bottom = kitPixels(NAME_ENDS_DP),
        )
    Row(held, verticalAlignment = KitCenterVertically) {
        val style = KitOverlineType
        val name = capitals(look.name)
        val arrow = capitals(ARROW)
        // As wide as the TextView was, or all the room left when that is less (a cut text is no narrower).
        val room = Modifier.weight(1f, fill = false).widthIn(max = textWidth(name, style)).fillMaxWidth()
        Text(name, room, Color(colors.accent), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
        Text(arrow, Modifier.width(textWidth(arrow, style)), Color(colors.accent), style = style)
    }
}

/**
 * The width a wrap_content TextView gave [text] in [style]: its line's width rounded up to a whole pixel
 * (Compose would make a text with spaced letters up to a pixel wider, see KitOverline).
 */
@Composable
private fun textWidth(text: String, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val pixels = remember(text, style, measurer) { ceil(measurer.measure(text, style).getLineRight(0)).toInt() }
    return with(LocalDensity.current) { pixels.toDp() }
}

/** [value] as ViewKit.overline showed it: translated and in capitals, then translated again by its TextView. */
private fun capitals(value: String): String {
    val text = (I18n.tr(value) ?: value).uppercase(Locale("ru"))
    return I18n.tr(text) ?: text
}
