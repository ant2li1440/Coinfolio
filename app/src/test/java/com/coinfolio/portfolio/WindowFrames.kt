package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.Window
import androidx.compose.runtime.snapshots.Snapshot

/**
 * Draws a window after each pass of its layout, as a device does; Robolectric draws no window. A view drawn by Compose
 * finishes its layout as it is drawn. A text field drawn by Compose in a dialog, which measures it at several widths,
 * is left so after each layout of the dialog: what the field noted as it was measured reaches Compose after the pass,
 * and Compose then waits for the window to be drawn. Without a drawing it would wait forever, and so would waitForIdle
 * (it asks for a new layout, which leaves the field so again). So what was noted is handed to Compose first, and then
 * the window is drawn, as a device would draw it on its next frame.
 */
object WindowFrames {
    /** From now on, draws [window] after each layout of it, while it is on screen. */
    @JvmStatic
    fun drawAfterLayout(window: Window) {
        val decor = window.decorView
        var frame: Bitmap? = null
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            if (decor.width > 0 && decor.height > 0 && decor.isAttachedToWindow) {
                val last = frame
                val bitmap = if (last != null && last.width == decor.width && last.height == decor.height) {
                    last
                } else {
                    Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                }
                frame = bitmap
                draw(decor, bitmap)
            }
        }
    }

    private fun draw(decor: View, bitmap: Bitmap) {
        Snapshot.sendApplyNotifications()
        bitmap.eraseColor(0)
        decor.draw(Canvas(bitmap))
    }
}
