package com.coinfolio.portfolio

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph
import com.coinfolio.portfolio.ui.kit.PageContent
import com.coinfolio.portfolio.ui.kit.PageView
import com.coinfolio.portfolio.ui.nav.PageRoute
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The page is the destination of the pages' navigation graph at its route: the graph's back stack is put where the
 * page shown is, and only the page on top draws, what it was given.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PageNavTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val page = PageView(activity, null).also { activity.setContentView(it) }

    /** A page that is one row tagged [tag]. */
    private class Tagged(private val tag: String) : PageContent {
        @Composable
        override fun Content() = Box(Modifier.fillMaxWidth().height(ROW_DP.dp).testTag(tag))
    }

    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** Runs what is queued and one frame, as a device does: Compose recomposes, then the window is laid out. */
    private fun frame() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
    }

    private fun drawn(tag: String) = UiNodes.tagged(page, tag).isNotEmpty()

    /** The graph's back stack, as its entries are: the same entries while the pages under the page shown stay. */
    private fun entries() = page.nav.controller.currentBackStack.value.filter { it.destination !is NavGraph }

    /** The routes of the controller's own back stack, each with its coin filled in. */
    private fun controllerStack() = entries().map { entry ->
        val coin = entry.arguments?.getString(PageRoute.COIN_ARGUMENT)
        val route = entry.destination.route!!
        if (coin == null) route else route.replace("{${PageRoute.COIN_ARGUMENT}}", coin)
    }

    @Test fun theGraphGoesWhereThePageShownIs() {
        assertEquals("The home page before any page", listOf("portfolio"), page.nav.stack)
        for (route in listOf("coin/bitcoin/history", "coin/ethereum", "analytics", "portfolio", PageRoute.SIGN_IN,
            "settings", "coin/bitcoin")) {
            page.show(route, Tagged(route))
            assertEquals(route, PageRoute.stack(route), page.nav.stack)
            assertEquals("The controller's own back stack: $route", page.nav.stack, controllerStack())
            assertEquals(route, page.nav.route)
        }
        page.show("nowhere", Tagged("nowhere"))
        assertEquals("A route that names no page is the home page's place", listOf("portfolio"), page.nav.stack)
        assertEquals(page.nav.stack, controllerStack())
    }

    @Test fun thePagesUnderThePageShownStayAsTheyWere() {
        page.show("coin/bitcoin", Tagged("coin"))
        val under = entries()
        page.show("coin/bitcoin/history", Tagged("history"))
        assertEquals(3, entries().size)
        for (i in under.indices) assertSame("Kept: ${page.nav.stack[i]}", under[i], entries()[i])
        page.show("coin/bitcoin", Tagged("coin again"))
        assertEquals("Back from the history to the same entries", under, entries())
        page.show("coin/bitcoin", Tagged("coin drawn again"))
        assertEquals("The same page drawn again moves nothing", under, entries())
    }

    @Test fun onlyThePageShownIsDrawnAtItsRoute() {
        page.show("analytics", Tagged("first"))
        frame()
        assertTrue(drawn("first"))
        page.show("coin/bitcoin", Tagged("second"))
        frame()
        assertFalse("The page left draws nothing", drawn("first"))
        assertTrue("The page shown is drawn in the frame after", drawn("second"))
        page.show("coin/bitcoin", Tagged("third"))
        frame()
        assertFalse("A page drawn again at the same route replaces it", drawn("second"))
        assertTrue(drawn("third"))
        page.show("coin/bitcoin", null)
        frame()
        assertNull(page.content)
        assertFalse("Nothing given, nothing drawn", drawn("third"))
    }

    @Test fun theGraphNeverTakesBack() {
        page.show("coin/bitcoin", Tagged("coin"))
        frame()
        // Two pages in the graph's stack, yet the screen's Back is not the graph's: the app goes back its own way.
        assertEquals(listOf("portfolio", "coin/bitcoin"), page.nav.stack)
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        page.show("portfolio", Tagged("home"))
        frame()
        // The app's own Back leaves the app from the home page: nothing of the graph's stands in its way.
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    private companion object {
        const val ROW_DP = 40
        const val FRAME_MS = 16L
    }
}
