package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Rect
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import com.coinfolio.portfolio.ui.kit.kitDialogButtonTag

/** What a dialog drawn by Compose (KitDialog) shows, for UiDialogs: its texts and buttons, found by their tags. */
internal object UiDrawnDialogs {
    /**
     * The button [which] of [dialog]: the node tagged so, said by its label; it is shown while it is laid out where a
     * screen reader finds it, whole while nothing cuts it, its window's view included. A button the dialog does not
     * offer is read as a platform dialog's: not shown (and pressing it fails, as nothing is there to tap).
     */
    fun button(dialog: Dialog, which: Int): UiDialogs.Button {
        val (root, node) = find(dialog, kitDialogButtonTag(which))
            ?: return UiDialogs.Button("", enabled = false, shown = false, wholeOnScreen = false, bounds = Rect()) {
                error("No button $which in $dialog: it shows no such button")
            }
        val label = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        val enabled = SemanticsProperties.Disabled !in node.config
        val seen = UiNodes.onScreen(root, node.boundsInRoot)
        val all = UiNodes.onScreen(root, ComposeRect(node.positionInRoot, node.size.toSize()))
        val window = Rect()
        val whole = seen == all && root.view.getGlobalVisibleRect(window) && window.contains(all)
        val tap = node.config.getOrNull(SemanticsActions.OnClick)?.action
        return UiDialogs.Button(label, enabled, true, whole, all) { tap?.invoke() == true }
    }

    /** The text of the node tagged [tag] in the window of [dialog], or null when it shows none. */
    fun text(dialog: Dialog, tag: String): String? =
        find(dialog, tag)?.second?.config?.getOrNull(SemanticsProperties.Text)?.joinToString(" ")

    /** The node tagged [tag] on screen in the window of [dialog], with the Compose root it is in. */
    private fun find(dialog: Dialog, tag: String): Pair<ViewRootForTest, SemanticsNode>? {
        val decor = dialog.window?.decorView ?: return null
        var found: Pair<ViewRootForTest, SemanticsNode>? = null
        UiNodes.walk(decor, { root, node ->
            if (found == null && node.config.getOrNull(SemanticsProperties.TestTag) == tag) found = root to node
        }) {}
        return found
    }
}
