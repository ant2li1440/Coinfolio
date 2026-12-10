package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.ComposeTestRule
import org.robolectric.Shadows.shadowOf

/**
 * Whether Compose draws anything in a window now: in the activity, or in a dialog over it.
 *
 * ComposeTestRule.waitForIdle expects it to. With nothing drawn by Compose in a window, it waits two seconds for
 * something to appear before it goes on. A test that has closed its last window with Compose in it, or that shows
 * none, so lost two seconds at each wait for nothing.
 */
object ComposeWindows {
    /** Whether a window on screen holds a view drawn by Compose. */
    @JvmStatic
    fun shown(): Boolean = windows().any { it.isAttachedToWindow && drawsCompose(it) }

    /** The top views of the windows on screen, as the window manager keeps them (bottom to top). */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun windows(): List<View> {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val manager = global.getMethod("getInstance").invoke(null)
        val views = global.getDeclaredField("mViews").apply { isAccessible = true }.get(manager) as List<View>
        return views.toList()
    }

    private fun drawsCompose(view: View): Boolean = view is ViewRootForTest ||
        view is ViewGroup && (0 until view.childCount).any { drawsCompose(view.getChildAt(it)) }
}

/**
 * Waits as [ComposeTestRule.waitForIdle] does while Compose draws something in a window ([ComposeWindows.shown]). With
 * nothing of it on screen, only runs what is due on the main thread, as waitForIdle does after its wait of two seconds.
 */
fun ComposeTestRule.waitForIdleIfShown() {
    if (ComposeWindows.shown()) waitForIdle() else shadowOf(Looper.getMainLooper()).idle()
}
