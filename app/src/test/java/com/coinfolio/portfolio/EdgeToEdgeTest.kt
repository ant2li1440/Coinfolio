package com.coinfolio.portfolio

import android.graphics.Insets
import android.os.Looper
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.IntRect
import androidx.core.view.WindowCompat
import com.coinfolio.portfolio.ui.nav.PageRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The window is laid out edge to edge, under the system bars, on every Android as Android 15 lays it out: what the
 * window tells of reaches the page, which keeps clear of the bars, the screen's cut-out and the keyboard itself. Until
 * Android 15 the bars keep the page's colours.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EdgeToEdgeTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(theme) }
    private val frame = ScreenFrame(activity, kit, motion, object : ScreenFrame.Host {
        override fun navigate(section: String) = Unit
        override fun addPurchase() = Unit
        override fun refreshPrices() = Unit
        override fun home() = true
        override fun scrolling() = Unit
    })

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The page on screen, with the tabs under it. */
    private fun shown() = frame.run {
        begin(theme, false, false, PageRoute.START)
        attach(theme, true, "portfolio")
        showColumn(listOf(BlankPart(ROW_DP, "row")), false, 0)
        idle()
        shell()!!
    }

    /** The window tells of what is over its edges, as Android tells it: from the top of the window's views. */
    private fun told(insets: WindowInsets) {
        activity.window.decorView.dispatchApplyWindowInsets(insets)
        idle()
    }

    @Test fun whatTheWindowTellsOfReachesThePageWhichKeepsClearOfIt() {
        AuroraTheme.applyWindow(activity)
        val shell = shown()
        val bars = Insets.of(0, kit.dp(STATUS_BAR_DP), 0, kit.dp(NAVIGATION_BAR_DP))
        val cutOut = Insets.of(kit.dp(CUT_OUT_DP), 0, 0, 0)
        told(
            WindowInsets.Builder()
                .setInsets(WindowInsets.Type.systemBars(), bars)
                .setInsets(WindowInsets.Type.displayCutout(), cutOut)
                .build(),
        )
        assertEquals(
            "The bars at the top and the bottom, the cut-out at the start",
            IntRect(kit.dp(CUT_OUT_DP), kit.dp(STATUS_BAR_DP), 0, kit.dp(NAVIGATION_BAR_DP)),
            shell.clearOf,
        )
        val keyboard = Insets.of(0, 0, 0, kit.dp(KEYBOARD_DP))
        told(
            WindowInsets.Builder()
                .setInsets(WindowInsets.Type.systemBars(), bars)
                .setInsets(WindowInsets.Type.ime(), keyboard)
                .build(),
        )
        assertEquals(
            "The keyboard over the navigation bar: the page and the tabs above it",
            IntRect(0, kit.dp(STATUS_BAR_DP), 0, kit.dp(KEYBOARD_DP)),
            shell.clearOf,
        )
    }

    @Test fun theBarsKeepThePagesColoursAndTheirIconsTheThemes() {
        AuroraTheme.applyWindow(activity)
        val window = activity.window
        val icons = WindowCompat.getInsetsController(window, window.decorView)
        assertFalse(theme.dark)
        assertEquals("The status bar as the page", theme.background, window.statusBarColor)
        assertEquals("The navigation bar as the tabs", theme.card, window.navigationBarColor)
        assertTrue("Dark icons on light", icons.isAppearanceLightStatusBars)
        assertTrue(icons.isAppearanceLightNavigationBars)
        AuroraTheme.setMode(activity, "dark")
        val dark = AuroraTheme.palette(activity)
        AuroraTheme.applyWindow(activity)
        assertTrue(dark.dark)
        assertEquals(dark.background, window.statusBarColor)
        assertEquals(dark.card, window.navigationBarColor)
        assertFalse("Light icons on dark", icons.isAppearanceLightStatusBars)
        assertFalse(icons.isAppearanceLightNavigationBars)
    }

    private companion object {
        const val ROW_DP = 40

        /** What the window tells of: the bars at the top and the bottom, a cut-out at the side, a keyboard. */
        const val STATUS_BAR_DP = 24
        const val NAVIGATION_BAR_DP = 48
        const val CUT_OUT_DP = 30
        const val KEYBOARD_DP = 300
    }
}
