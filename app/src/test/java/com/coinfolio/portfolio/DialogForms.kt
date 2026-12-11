package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup

/**
 * The form of a dialog that shows one (KitDialog.setView), as tests find it: where it is in the dialog's window, and
 * its picture cut from the window's. Found here, so the tests hold however the dialog puts the form in its window.
 */
object DialogForms {
    /** Where [dialog]'s form is in its window, in the window's pixels: as wide and as high as it is shown. */
    fun place(dialog: Dialog): Rect {
        val form = requireNotNull(form(dialog)) { "The dialog shows no form" }
        val at = IntArray(2).also { form.getLocationInWindow(it) }
        return Rect(at[0], at[1], at[0] + form.width, at[1] + form.height)
    }

    /** The texts [dialog]'s form shows, whether in sight or not; none when it shows no form. */
    fun texts(dialog: Dialog): List<String> =
        form(dialog)?.let { form -> UiNodes.texts(form, whole = true).map { it.value } }.orEmpty()

    /**
     * [dialog]'s form cut from [drawn], its window drawn: with [below] pixels more under it (what of a form that
     * scrolls itself lies out of sight below, drawn with a window laid out as high as all of it).
     */
    fun cut(drawn: Bitmap, dialog: Dialog, below: Int = 0): Bitmap {
        val place = place(dialog)
        return Bitmap.createBitmap(drawn, place.left, place.top, place.width(), place.height() + below)
    }

    /** How much of [dialog]'s form lies out of sight below, in pixels: 0 when it is all in sight. */
    fun belowSight(dialog: Dialog): Int = UiScroll.belowSight(dialog.window!!.decorView)

    /** The form's view, in the place AlertDialog keeps for a view of a dialog's own; null when there is none. */
    private fun form(dialog: Dialog): View? = dialog.findViewById<ViewGroup>(android.R.id.custom)?.getChildAt(0)
}
