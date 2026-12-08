package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText

/**
 * A form field that is easy to edit with a thumb: the first tap puts the cursor after the
 * text (not wherever the finger landed in empty space), and backspace with the cursor at the
 * very start deletes the character after it instead of doing nothing.
 */
class NumberField(context: Context) : EditText(context) {
    /** Set while [takeCursor] gives the field the cursor, so taking it does not move the cursor after the text. */
    private var placing = false

    private fun atStart() = selectionStart == 0 && selectionEnd == 0 && length() > 0

    /**
     * Takes the cursor and puts it [at] that place in the text, as when the field gets back the cursor it had before
     * the screen was rebuilt (a tap still puts it after the text).
     */
    fun takeCursor(at: Int) {
        placing = true
        try {
            requestFocus()
        } finally {
            placing = false
        }
        setSelection(at.coerceIn(0, length()))
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
                if (beforeLength > 0 && afterLength == 0 && atStart()) {
                    super.deleteSurroundingText(0, minOf(beforeLength, length()))
                } else {
                    super.deleteSurroundingText(beforeLength, afterLength)
                }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_DEL && atStart()) {
                    if (event.action == KeyEvent.ACTION_DOWN) text.delete(0, 1)
                    return true
                }
                return super.sendKeyEvent(event)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DEL && atStart()) { text.delete(0, 1); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocused: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocused)
        if (focused && !placing) post { if (hasFocus()) setSelection(length()) }
    }
}
