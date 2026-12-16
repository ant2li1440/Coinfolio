package com.coinfolio.portfolio.ui.kit

import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.VogueType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The Material 3 theme is the app's own tokens, and nothing else: no colour of Material's baseline is left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp")
class KitThemeTest {
    @Before fun setUp() {
        AppLanguage.use(false)
    }

    @After fun tearDown() {
        KitTheme.palette = AuroraTheme.light()
    }

    private fun AuroraTheme.Palette.tokens(): Set<Color> = listOf(
        background, background2, card, raised, text, muted, accent, accentSoft, soft, blue, border,
        positive, negative, positiveText, negativeText, primaryStart, primaryEnd, primaryText, shadow,
        chartLine, chartInvested, chartGrid, gold, goldSoft, successBackground, dangerBackground, warning,
        disabled, primaryPressed,
    ).map { Color(it) }.toSet()

    private fun ColorScheme.roles(): Map<String, Color> = mapOf(
        "primary" to primary, "onPrimary" to onPrimary, "primaryContainer" to primaryContainer,
        "onPrimaryContainer" to onPrimaryContainer, "inversePrimary" to inversePrimary,
        "secondary" to secondary, "onSecondary" to onSecondary, "secondaryContainer" to secondaryContainer,
        "onSecondaryContainer" to onSecondaryContainer, "tertiary" to tertiary, "onTertiary" to onTertiary,
        "tertiaryContainer" to tertiaryContainer, "onTertiaryContainer" to onTertiaryContainer,
        "background" to background, "onBackground" to onBackground, "surface" to surface,
        "onSurface" to onSurface, "surfaceVariant" to surfaceVariant, "onSurfaceVariant" to onSurfaceVariant,
        "surfaceTint" to surfaceTint, "inverseSurface" to inverseSurface, "inverseOnSurface" to inverseOnSurface,
        "error" to error, "onError" to onError, "errorContainer" to errorContainer,
        "onErrorContainer" to onErrorContainer, "outline" to outline, "outlineVariant" to outlineVariant,
        "scrim" to scrim, "surfaceBright" to surfaceBright, "surfaceDim" to surfaceDim,
        "surfaceContainer" to surfaceContainer, "surfaceContainerHigh" to surfaceContainerHigh,
        "surfaceContainerHighest" to surfaceContainerHighest, "surfaceContainerLow" to surfaceContainerLow,
        "surfaceContainerLowest" to surfaceContainerLowest,
    )

    @Test fun everyColourOfTheSchemeIsATokenOfThePalette() {
        for (palette in listOf(AuroraTheme.light(), AuroraTheme.dark())) {
            val tokens = palette.tokens()
            val scheme = KitTheme.colorScheme(palette)
            // The scrim is a shade over the page behind a dialog, not a colour of the design: Material's own black.
            val roles = scheme.roles() - "scrim"
            for ((role, colour) in roles) {
                assertTrue("${if (palette.dark) "dark" else "light"} $role is not a token", colour in tokens)
            }
        }
    }

    @Test fun theMainRolesAreTheTokensTheAppAlreadyDrawsWith() {
        for (palette in listOf(AuroraTheme.light(), AuroraTheme.dark())) {
            val scheme = KitTheme.colorScheme(palette)
            assertEquals(Color(palette.accent), scheme.primary)
            assertEquals(Color(palette.primaryText), scheme.onPrimary)
            assertEquals(Color(palette.background), scheme.background)
            assertEquals(Color(palette.text), scheme.onBackground)
            assertEquals(Color(palette.card), scheme.surface)
            assertEquals(Color(palette.text), scheme.onSurface)
            assertEquals(Color(palette.muted), scheme.onSurfaceVariant)
            assertEquals(Color(palette.negative), scheme.error)
            assertEquals(Color(palette.border), scheme.outline)
        }
    }

    @Test fun headingsAreInTheDisplayFamilyAndEverythingElseInTheBodyFamily() {
        val type = KitTheme.typography
        val display = listOf(type.displayLarge, type.displayMedium, type.displaySmall,
            type.headlineLarge, type.headlineMedium, type.headlineSmall)
        val body = listOf(type.titleLarge, type.titleMedium, type.titleSmall, type.bodyLarge, type.bodyMedium,
            type.bodySmall, type.labelLarge, type.labelMedium, type.labelSmall)
        display.forEach { assertEquals(VogueType.display, it.fontFamily) }
        body.forEach { assertEquals(VogueType.body, it.fontFamily) }
    }

    @Test fun theThemeOnScreenFollowsThePaletteTheAppSwitchesTo() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val root = FrameLayout(activity).also { activity.setContentView(it) }
        var primary = Color.Unspecified
        var family: FontFamily? = null
        root.addView(ComposeView(activity).apply {
            setContent {
                CoinfolioTheme {
                    primary = MaterialTheme.colorScheme.primary
                    family = LocalTextStyle.current.fontFamily
                }
            }
        }, FrameLayout.LayoutParams(-1, -1))
        layout(root)
        assertEquals(Color(AuroraTheme.light().accent), primary)
        assertEquals(VogueType.body, family)

        KitTheme.palette = AuroraTheme.dark()
        layout(root)
        assertEquals(Color(AuroraTheme.dark().accent), primary)
    }

    private fun layout(root: View) {
        root.measure(View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, SIZE, SIZE)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private companion object {
        const val SIZE = 720
    }
}
