package com.coinfolio.portfolio

import android.graphics.Rect
import android.view.View
import android.widget.EditText

/**
 * The text fields of a window as a screen reader finds them, as UiNodes finds its controls: what is typed in a field,
 * its hint, what it is called, whether it has the cursor and where. Robolectric and device tests use it on the main
 * thread. (Fields are still EditTexts; a Compose field is to be read here too once the first one is drawn, so the
 * tests that use this need not change.)
 */
object UiFields {
    /**
     * A text field: what is typed in it, its [hint] (shown while it is empty), what a screen reader calls it, where
     * the cursor is in it (null when the field does not have the cursor), and where the field is on screen.
     */
    class Field(
        val text: String,
        val hint: String,
        val description: String,
        val cursor: Int?,
        val bounds: Rect,
        private val write: (String, Int) -> Unit,
    ) {
        /** Whether the field has the cursor. */
        val focused: Boolean get() = cursor != null

        /**
         * Puts [value] in the field in place of what was there, as typing it would, the cursor [at] that place in it
         * (after it unless said otherwise).
         */
        fun type(value: String, at: Int = value.length) = write(value, at)
    }

    /** Every visible text field under [root], in drawing order. */
    @JvmStatic fun all(root: View): List<Field> = mutableListOf<Field>().also { out ->
        UiNodes.walk(root, { _, _ -> }) { view -> if (view is EditText) out += field(view) }
    }

    private fun field(view: EditText): Field {
        val write = { value: String, at: Int ->
            view.setText(value)
            view.setSelection(at)
        }
        val hint = view.hint?.toString().orEmpty()
        val description = view.contentDescription?.toString().orEmpty()
        val cursor = if (view.hasFocus()) view.selectionStart else null
        return Field(view.text.toString(), hint, description, cursor, UiNodes.screenBounds(view), write)
    }
}
