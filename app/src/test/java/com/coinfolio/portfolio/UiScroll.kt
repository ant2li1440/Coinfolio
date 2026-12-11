package com.coinfolio.portfolio

import android.graphics.Rect
import android.view.View
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import kotlin.math.min
import kotlin.math.roundToInt

/** What a test needs to know of the parts of a window that scroll, and how it brings a part into sight. */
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

    /**
     * Scrolls the Compose column under [root] that holds the part saying [said] (its text, or what a screen reader
     * calls it) by as little as it takes for all of the part, and [around] pixels above and below it, to be in sight,
     * as a ScrollView asked to show a child's rectangle (View.requestRectangleOnScreen) scrolled. The column runs to it
     * as Compose's next frames come; true when it was asked to scroll, false when the part is in sight already or no
     * column that scrolls holds it.
     */
    @JvmStatic
    @JvmOverloads
    fun bringIntoSight(root: View, said: String, around: Int = 0): Boolean {
        val node = find(root, said)?.second
        val column = generateSequence(node?.parent) { it.parent }.firstOrNull {
            SemanticsProperties.VerticalScrollAxisRange in it.config && SemanticsActions.ScrollBy in it.config
        }
        if (node == null || column == null) return false
        val top = node.positionInRoot.y - around
        val bottom = node.positionInRoot.y + node.size.height + around
        val sight = column.boundsInRoot
        val by = when {
            top < sight.top -> top - sight.top
            bottom > sight.bottom -> min(bottom - sight.bottom, top - sight.top)
            else -> 0f
        }
        return by != 0f && column.config[SemanticsActions.ScrollBy].action?.invoke(0f, by) == true
    }

    /**
     * Whether all of the part under [root] saying [said] is on screen: nothing that holds it (a column that scrolls)
     * cuts any of it off, and its window shows all of it.
     */
    @JvmStatic fun wholeInSight(root: View, said: String): Boolean {
        val (owner, node) = find(root, said) ?: return false
        val seen = UiNodes.onScreen(owner, node.boundsInRoot)
        val all = UiNodes.onScreen(owner, ComposeRect(node.positionInRoot, node.size.toSize()))
        val window = Rect()
        return seen == all && owner.view.getGlobalVisibleRect(window) && window.contains(all)
    }

    /** The first part drawn by Compose under [root] that says [said], as a screen reader finds it, and its root. */
    private fun find(root: View, said: String): Pair<ViewRootForTest, SemanticsNode>? {
        var found: Pair<ViewRootForTest, SemanticsNode>? = null
        UiNodes.walk(root, { owner, node -> if (found == null && node.says(said)) found = owner to node }, true) { }
        return found
    }

    /** Whether this node says [said]: its text, or what a screen reader calls it. */
    private fun SemanticsNode.says(said: String): Boolean =
        config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") == said ||
            config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") == said
}
