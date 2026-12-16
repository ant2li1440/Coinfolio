package com.coinfolio.portfolio.ui.kit

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.VogueType

/**
 * The app's one design system as Material 3 sees it. Its colours are the palette's (VogueTheme's tokens, light or
 * dark) and its type is Vogue's: Cormorant for the display and headline roles, Manrope for the rest. Every Compose
 * root draws in it, so what Material 3 draws by itself (a Text given no style, a ripple given no colour) is in the
 * app's colours and type, not Material's own.
 */
object KitTheme {
    private val shown = mutableStateOf(AuroraTheme.light())

    /** The palette the app is drawn in now; set as the theme changes, and Compose roots follow it. */
    @JvmStatic
    var palette: AuroraTheme.Palette
        get() = shown.value
        set(value) {
            Snapshot.withMutableSnapshot { shown.value = value }
        }

    /** Vogue's type in Material 3's roles, at Material 3's sizes. */
    val typography: Typography = Typography().let { m ->
        val display = VogueType.display
        val body = VogueType.body
        fun TextStyle.of(family: FontFamily) = copy(fontFamily = family)
        Typography(
            displayLarge = m.displayLarge.of(display), displayMedium = m.displayMedium.of(display),
            displaySmall = m.displaySmall.of(display), headlineLarge = m.headlineLarge.of(display),
            headlineMedium = m.headlineMedium.of(display), headlineSmall = m.headlineSmall.of(display),
            titleLarge = m.titleLarge.of(body), titleMedium = m.titleMedium.of(body),
            titleSmall = m.titleSmall.of(body), bodyLarge = m.bodyLarge.of(body), bodyMedium = m.bodyMedium.of(body),
            bodySmall = m.bodySmall.of(body), labelLarge = m.labelLarge.of(body), labelMedium = m.labelMedium.of(body),
            labelSmall = m.labelSmall.of(body),
        )
    }

    /** The palette's colours in Material 3's roles. */
    fun colorScheme(p: AuroraTheme.Palette): ColorScheme {
        val base = if (p.dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = Color(p.accent), onPrimary = Color(p.primaryText),
            primaryContainer = Color(p.goldSoft), onPrimaryContainer = Color(p.text), inversePrimary = Color(p.gold),
            secondary = Color(p.gold), onSecondary = Color(if (p.dark) p.background else p.text),
            secondaryContainer = Color(p.raised), onSecondaryContainer = Color(p.text),
            tertiary = Color(p.positive), onTertiary = Color(p.card),
            tertiaryContainer = Color(p.successBackground), onTertiaryContainer = Color(p.positive),
            background = Color(p.background), onBackground = Color(p.text),
            surface = Color(p.card), onSurface = Color(p.text),
            surfaceVariant = Color(p.raised), onSurfaceVariant = Color(p.muted), surfaceTint = Color(p.accent),
            inverseSurface = Color(p.text), inverseOnSurface = Color(p.card),
            error = Color(p.negative), onError = Color(p.card),
            errorContainer = Color(p.dangerBackground), onErrorContainer = Color(p.negative),
            outline = Color(p.border), outlineVariant = Color(p.chartGrid),
            surfaceBright = Color(p.card), surfaceDim = Color(p.background),
            surfaceContainerLowest = Color(p.card), surfaceContainerLow = Color(p.card),
            surfaceContainer = Color(p.card), surfaceContainerHigh = Color(p.raised),
            surfaceContainerHighest = Color(p.raised),
        )
    }
}

/** Draws [content] in the app's design system, in [palette]'s colours (the app's palette now, unless given). */
@Composable
fun CoinfolioTheme(palette: AuroraTheme.Palette = KitTheme.palette, content: @Composable () -> Unit) {
    val scheme = remember(palette) { KitTheme.colorScheme(palette) }
    MaterialTheme(colorScheme = scheme, typography = KitTheme.typography, content = content)
}
