package com.coinfolio.portfolio

import android.view.View
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlin.math.roundToInt

/** What a test needs to know of the parts of a window that scroll. */
object UiScroll {
    /**
     * How much of what scrolls under [root] lies below what it shows, in pixels (the most of any Compose part that
     * scrolls up and down; 0 when none does). A ScrollView's child is as high as all of it; a Compose column that
     * scrolls itself is only as high as its place, and the rest of it this much further down.
     */
    @JvmStatic fun belowSight(root: View): Int {
        var most = 0f
        UiNodes.walk(root, { _, node ->
            node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let {
                most = maxOf(most, it.maxValue() - it.value())
            }
        }) { }
        return most.roundToInt()
    }
}
