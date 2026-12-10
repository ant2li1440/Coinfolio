package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.nav.PageRoute
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The bottom bar of the signed-in screens, as a screen reader finds it: five tabs in order, the
 * open one selected, each tab going where it says and the plus adding a purchase.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class BottomBarTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(theme) }
    private val calls = mutableListOf<String>()
    private val frame by lazy {
        ScreenFrame(activity, kit, motion, object : ScreenFrame.Host {
            override fun navigate(section: String) {
                calls += section
            }
            override fun addPurchase() {
                calls += "add"
            }
            override fun refreshPrices() = Unit
            override fun home() = true
            override fun scrolling() = Unit
        })
    }

    @Before fun russian() = I18n.use(false)

    /** Lets Compose finish what the test started, then closes the activity (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdle()
        I18n.use(false)
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The bar with [tab] open, laid out on the whole screen, once Compose (if it draws it) is idle. */
    private fun bar(tab: String?): View {
        frame.begin(theme, false, false, PageRoute.START)
        frame.attach(theme, true, tab)
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        val decor = activity.window.decorView
        val metrics = activity.resources.displayMetrics
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        return frame.bottomNavigation
    }

    /** The tabs inside [bar], left to right. */
    private fun tabs(bar: View): List<UiNodes.Node> {
        val at = IntArray(2).also { bar.getLocationOnScreen(it) }
        val area = android.graphics.Rect(at[0], at[1], at[0] + bar.width, at[1] + bar.height)
        return UiNodes.all(bar.rootView).filter { area.contains(it.bounds) }.sortedBy { it.bounds.left }
    }

    @Test fun fiveTabsInOrderWithTheOpenOneSelected() {
        val tabs = tabs(bar("analytics"))
        assertEquals(LABELS, tabs.map { it.description })
        assertEquals(listOf(false, true, false, false, false), tabs.map { it.selected })
        assertEquals(listOf(false, false, false, false, true), tabs(bar("settings")).map { it.selected })
        assertTrue("A page outside the tabs selects none", tabs(bar(null)).none { it.selected })
    }

    @Test fun eachTabGoesWhereItSaysAndThePlusAddsAPurchase() {
        for (tab in tabs(bar("portfolio"))) assertTrue(tab.description, tab.click())
        assertEquals(listOf("portfolio", "analytics", "add", "purchases", "settings"), calls)
    }

    @Test fun theBarIs66dpHighAndItsTabsShareItsWidth() {
        val bar = bar("portfolio")
        val density = activity.resources.displayMetrics.density
        assertEquals(Math.round(66 * density), bar.height)
        assertEquals(Math.round(activity.resources.displayMetrics.widthPixels - 24 * density), bar.width)
        val widths = tabs(bar).map { it.bounds.width() }
        assertTrue("Equal tabs: $widths", widths.max() - widths.min() <= 1)
        assertTrue("The tabs fill the bar but its padding: $widths", widths.sum() >= bar.width - 8 * density - 5)
    }

    @Test fun theTabsSpeakEnglishInEnglish() {
        I18n.use(true)
        val english = listOf("Portfolio", "Analytics", "Add", "Purchases", "Settings")
        assertEquals(english, tabs(bar("portfolio")).map { it.description })
    }

    private companion object {
        val LABELS = listOf("Портфель", "Аналитика", "Добавить", "Покупки", "Настройки")
    }
}
