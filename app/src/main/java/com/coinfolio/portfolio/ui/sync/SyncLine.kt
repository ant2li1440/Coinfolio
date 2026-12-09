package com.coinfolio.portfolio.ui.sync

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.KitLabel
import com.coinfolio.portfolio.ui.kit.KitPageAction
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import java.util.function.BooleanSupplier

/** Space above and below the line, and above and below the button (dp). */
private const val ABOVE_DP = 12
private const val BELOW_DP = 4
private const val BUTTON_MARGIN_DP = 4

/** The line's text size (sp). */
private const val LINE_SP = 12

/**
 * The sync line under a page, drawn by Compose as the TextView and the button of the page's column drew it:
 * what the sync is doing, in its tone's colour, and, when the sync failed, the way to the account ([account]),
 * [cut] at its edges when the column cuts its Views (the home page's does not). [show] changes the line while
 * the page stays, as the sync tells it.
 *
 * The sync tells the line from outside Compose (also when its page is gone), so each change is written in a
 * snapshot of its own and applied at once: none is left pending in the global snapshot until someone applies it.
 * (In the tests nobody may, and Compose's test clock then never finds the app idle.)
 */
class SyncLine(
    context: Context,
    private val account: PageAction?,
    private val motion: BooleanSupplier,
    private val cut: Boolean,
) {
    private val shown = mutableStateOf(Shown("", 0))

    /** The line's view, for a page built from Views. */
    val view: View by lazy { ComposeView(context).apply { setContent { Line() } } }

    /** The line as a part of a page drawn as one Compose view. */
    val part: PagePart = object : PagePart {
        @Composable
        override fun Content() = Line()
    }

    /** Shows [line] in [color]. */
    fun show(line: String, color: Int) {
        Snapshot.withMutableSnapshot { shown.value = Shown(line, color) }
    }

    @Composable
    private fun Line() {
        val now by shown
        Column(Modifier.fillMaxWidth()) {
            KitLabel(
                now.line,
                kitType(LINE_SP.sp),
                now.color,
                Modifier.padding(top = kitPixels(ABOVE_DP), bottom = kitPixels(BELOW_DP)),
            )
            account?.let { KitPageAction(it, motion, Modifier.padding(vertical = kitPixels(BUTTON_MARGIN_DP)), cut) }
        }
    }

    private data class Shown(val line: String, val color: Int)
}
