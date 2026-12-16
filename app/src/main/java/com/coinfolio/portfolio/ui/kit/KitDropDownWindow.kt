package com.coinfolio.portfolio.ui.kit

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.PopupWindow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.max

/**
 * The theme's drop-down list (spinnerStyle), as a Spinner made now takes it: its background, with the arrow, a copy of
 * its own; the room the background leaves round the chosen row ([padding]); the least size of the list; the context
 * its open list is made in ([popupContext]: in the style's popupTheme, when it gives one) and the room the open
 * window's background leaves round its rows ([listPadding]).
 */
internal class DropDownParts(context: Context) {
    val background: Drawable
    val padding = Rect()
    val minWidth: Int
    val minHeight: Int
    val popupContext: Context
    val listPadding = Rect()
    val drawn: KitThemeDrawables

    init {
        val style = context.obtainStyledAttributes(null, ATTRIBUTES, android.R.attr.spinnerStyle, 0)
        background = requireNotNull(style.getDrawable(ATTRIBUTES.indexOf(android.R.attr.background))).mutate()
        val popupTheme = style.getResourceId(ATTRIBUTES.indexOf(android.R.attr.popupTheme), 0)
        val leastWidth = style.getDimensionPixelSize(ATTRIBUTES.indexOf(android.R.attr.minWidth), 0)
        val leastHeight = style.getDimensionPixelSize(ATTRIBUTES.indexOf(android.R.attr.minHeight), 0)
        style.recycle()
        background.getPadding(padding)
        minWidth = max(leastWidth, background.minimumWidth)
        minHeight = max(leastHeight, background.minimumHeight)
        popupContext = if (popupTheme != 0) ContextThemeWrapper(context, popupTheme) else context
        KitThemeDrawables.of(popupContext.theme, android.R.attr.spinnerStyle, android.R.attr.popupBackground)
            .getPadding(listPadding)
        drawn = KitThemeDrawables(background)
    }

    /** The background's state: pressed or not, in a window that has the focus or not, as a View's. */
    fun state(pressed: Boolean, focused: Boolean): IntArray = listOfNotNull(
        android.R.attr.state_window_focused.takeIf { focused },
        android.R.attr.state_enabled,
        android.R.attr.state_pressed.takeIf { pressed },
    ).toIntArray()

    private companion object {
        /** In the order of their ids, as obtainStyledAttributes reads them. */
        val ATTRIBUTES = intArrayOf(
            android.R.attr.background,
            android.R.attr.minWidth,
            android.R.attr.minHeight,
            android.R.attr.popupTheme,
        ).sortedArray()
    }
}

/**
 * What the list's last layout found, in pixels: where it is in its view ([left], [top]); the open list's [width],
 * where it opens from the list's corner ([across], [down]), the room its window's background takes above and below
 * its rows ([around]), and the heights of its rows from the first, as far as they reach down the screen ([rows]).
 */
internal class DropDownSizes {
    var left = 0
    var top = 0
    var width = 0
    var across = 0
    var down = 0
    var around = 0
    var rows = IntArray(0)

    /** How tall the rows are together, at most [most] (ListView.measureHeightOfChildren). */
    fun rowsHeight(most: Int): Int {
        var height = 0
        for (row in rows) {
            height += row
            if (height >= most) return most
        }
        return height
    }
}

/**
 * The open list of a drop-down list over [anchor], the view the closed list is drawn in, made as Spinner makes its
 * list (ListPopupWindow): the theme's pop-up window (spinnerStyle's popupBackground, elevation, transitions, and
 * overlapAnchor, which opens it over the closed list), modal, not taking the keyboard, as wide and as tall as Spinner
 * makes it ([DropDownSizes]), at most down to the bottom of the screen. Back and a tap outside it close it; so does
 * the closed list leaving the screen. Its rows are drawn by Compose in the closed list's [composition], so they see
 * what it sees.
 */
internal class DropDownWindow(private val anchor: View, private val composition: CompositionContext) {
    private var window: PopupWindow? = null
    private var sizes: DropDownSizes? = null

    /** The closed list's window was laid out again: its open list closes when it left the screen, or follows it. */
    private val follow = ViewTreeObserver.OnGlobalLayoutListener {
        val open = window ?: return@OnGlobalLayoutListener
        if (!anchor.isShown || !anchor.getGlobalVisibleRect(Rect())) {
            open.dismiss()
        } else {
            sizes?.let { open.update(anchor, it.left + it.across, it.top + it.down, it.width, height(open, it)) }
        }
    }

    /**
     * Opens the list, in [context] (DropDownParts.popupContext), of [sizes], showing [rows]; they are given what
     * closes it. Nothing happens while it is open.
     */
    fun open(context: Context, sizes: DropDownSizes, rows: @Composable (close: () -> Unit) -> Unit) {
        if (window?.isShowing == true) return
        val open = PopupWindow(context, null, android.R.attr.spinnerStyle, 0)
        open.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        open.isFocusable = true
        open.isOutsideTouchable = true
        open.windowLayoutType = WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
        // Kept on the screen, as Spinner's list is; before Android 10 it has no public way to ask.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) open.setIsClippedToScreen(true)
        open.contentView = ComposeView(context).apply {
            setParentCompositionContext(composition)
            setViewTreeLifecycleOwner(anchor.findViewTreeLifecycleOwner())
            setViewTreeViewModelStoreOwner(anchor.findViewTreeViewModelStoreOwner())
            setViewTreeSavedStateRegistryOwner(anchor.findViewTreeSavedStateRegistryOwner())
            setContent { CoinfolioTheme { rows(open::dismiss) } }
        }
        open.width = sizes.width
        open.height = height(open, sizes)
        open.setOnDismissListener {
            anchor.viewTreeObserver.removeOnGlobalLayoutListener(follow)
            window = null
            this.sizes = null
        }
        window = open
        this.sizes = sizes
        open.showAsDropDown(anchor, sizes.left + sizes.across, sizes.top + sizes.down, Gravity.NO_GRAVITY)
        anchor.viewTreeObserver.addOnGlobalLayoutListener(follow)
    }

    /** Closes the list, if it is open: the closed list left its window. */
    fun close() {
        window?.dismiss()
    }

    /** How tall [open] is for [sizes]: its rows, at most as far as the screen lets it go, and its padding. */
    private fun height(open: PopupWindow, sizes: DropDownSizes): Int {
        // Reaching the bottom of the screen, the keyboard aside (the list does not take it).
        val most = open.getMaxAvailableHeight(anchor, sizes.top + sizes.down, true)
        val rows = sizes.rowsHeight(most)
        return if (rows > 0) rows + sizes.around else 0
    }
}

/**
 * The rows of an open list, from [chosen] at the top, or as near the top as the list lets it be when the last rows
 * do not fill it (as ListView.setSelection); a tap on a row, which spreads from the finger, tells [pick] which.
 */
@Composable
internal fun DropDownRows(rows: KitDropDownRows, chosen: Int, pick: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(max(0, chosen))) {
        items(rows.count) { row ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable(remember { MutableInteractionSource() }, ripple()) { pick(row) },
            ) { rows.open(row) }
        }
    }
}
