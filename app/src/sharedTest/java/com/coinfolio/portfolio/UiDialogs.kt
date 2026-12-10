package com.coinfolio.portfolio

import android.app.AlertDialog
import android.app.Dialog
import android.content.DialogInterface
import android.content.res.Resources
import android.graphics.Rect
import android.view.View
import android.widget.ListView
import android.widget.TextView
import com.coinfolio.portfolio.ui.kit.KIT_DIALOG_MESSAGE
import com.coinfolio.portfolio.ui.kit.KIT_DIALOG_TITLE

/**
 * What an open dialog shows, read from its window as a person sees it: its title, its message, its list of choices and
 * its buttons.
 * Robolectric and device tests read a dialog through it, not through what the platform's AlertDialog was given, so a
 * dialog can come to be drawn by Compose without rewriting them: a platform dialog and one drawn by Compose (KitDialog)
 * are read alike. Each fails when there is no [Dialog] to read.
 */
object UiDialogs {
    /**
     * A button of a dialog: its label, whether it can be used, whether it is shown, whether all of it is on screen
     * (not cut off by the window), where it is on screen; [press] taps it as a finger would.
     */
    class Button(
        val text: String,
        val enabled: Boolean,
        val shown: Boolean,
        val wholeOnScreen: Boolean,
        val bounds: Rect,
        private val tap: () -> Boolean,
    ) {
        /** Taps the button; true when it was handled. */
        fun press(): Boolean = tap()
    }

    /** The title [dialog] shows, or null when it shows none. */
    @JvmStatic fun title(dialog: Dialog?): String? = when (val opened = opened(dialog)) {
        is KitDialog -> UiDrawnDialogs.text(opened, KIT_DIALOG_TITLE)
        else -> shownText(dialog, platformId("alertTitle"))
    }

    /** The message [dialog] shows, or null when it shows none. */
    @JvmStatic fun message(dialog: Dialog?): String? = when (val opened = opened(dialog)) {
        is KitDialog -> UiDrawnDialogs.text(opened, KIT_DIALOG_MESSAGE)
        else -> shownText(dialog, android.R.id.message)
    }

    /** The button that agrees («Сохранить», «Удалить», «Да»). */
    @JvmStatic fun positive(dialog: Dialog?): Button = button(dialog, DialogInterface.BUTTON_POSITIVE)

    /** The button that goes back without doing it («Отмена», «Закрыть»). */
    @JvmStatic fun negative(dialog: Dialog?): Button = button(dialog, DialogInterface.BUTTON_NEGATIVE)

    /** The third button, apart from the other two («Удалить» in a form, «Назад»). */
    @JvmStatic fun neutral(dialog: Dialog?): Button = button(dialog, DialogInterface.BUTTON_NEUTRAL)

    /** The rows of the list of choices [dialog] shows, as they read, scrolled off or not; empty without a list. */
    @JvmStatic fun items(dialog: Dialog?): List<String> = when (val opened = opened(dialog)) {
        is KitDialog -> UiDrawnDialogs.items(opened)
        else -> list(opened)?.let(::rows).orEmpty()
    }

    /** The row of [dialog]'s list that is checked (a list to pick one of), or -1 when none is. */
    @JvmStatic fun chosen(dialog: Dialog?): Int = when (val opened = opened(dialog)) {
        is KitDialog -> UiDrawnDialogs.chosen(opened)
        else -> list(opened)?.checkedItemPosition ?: ListView.INVALID_POSITION
    }

    /** Taps the row [index] of [dialog]'s list as a finger would; true when it was handled. */
    @JvmStatic fun choose(dialog: Dialog?, index: Int): Boolean = when (val opened = opened(dialog)) {
        is KitDialog -> UiDrawnDialogs.choose(opened, index)
        else -> tapRow(list(opened) ?: error("No list in $dialog: it shows no choices"), index, dialog)
    }

    /** The button of [dialog] in the place [which] (DialogInterface.BUTTON_POSITIVE, _NEGATIVE or _NEUTRAL). */
    @JvmStatic fun button(dialog: Dialog?, which: Int): Button {
        val opened = opened(dialog)
        if (opened is KitDialog) return UiDrawnDialogs.button(opened, which)
        val view = (opened as? AlertDialog)?.getButton(which)
            ?: error("No button $which in $dialog: it is not open, or it is not a dialog with buttons")
        val shown = view.isShown
        val visible = Rect()
        val whole = shown && view.getGlobalVisibleRect(visible) &&
            visible.width() == view.width && visible.height() == view.height
        return Button(view.text.toString(), view.isEnabled, shown, whole, UiNodes.screenBounds(view)) {
            view.performClick()
        }
    }
}

/** The list of choices of [dialog], or null when it shows none. */
private fun list(dialog: Dialog?): ListView? =
    (opened(dialog) as? AlertDialog)?.listView?.takeIf { it.adapter != null }

/** The rows of [list], as each reads, scrolled off or not. */
private fun rows(list: ListView): List<String> = (0 until list.adapter.count).map { row ->
    (list.adapter.getView(row, null, list) as? TextView)?.text?.toString() ?: list.adapter.getItem(row).toString()
}

/** Taps the row [index] of [list] (the list of [dialog]) as a finger would; true when it was handled. */
private fun tapRow(list: ListView, index: Int, dialog: Dialog?): Boolean {
    require(index in 0 until list.count) { "No row $index in the list of $dialog: it has ${list.count}" }
    val row = list.getChildAt(index - list.firstVisiblePosition)
    return list.performItemClick(row, index, list.getItemIdAtPosition(index))
}

/** The text of the view [id] in the window of [dialog], when it and all that holds it are shown. */
private fun shownText(dialog: Dialog?, id: Int): String? {
    val view = opened(dialog).window?.decorView?.findViewById<TextView>(id) ?: return null
    return view.text?.toString()?.takeIf { shownInWindow(view) }
}

private fun opened(dialog: Dialog?): Dialog = requireNotNull(dialog) { "No dialog to read" }

/** Whether [view] and everything holding it in its window are visible: the window itself may be closed. */
private fun shownInWindow(view: View): Boolean =
    generateSequence(view) { it.parent as? View }.all { it.visibility == View.VISIBLE }

/** A view's id inside the platform's own layouts (the dialog's title has no public one). */
private fun platformId(name: String): Int = Resources.getSystem().getIdentifier(name, "id", "android")
