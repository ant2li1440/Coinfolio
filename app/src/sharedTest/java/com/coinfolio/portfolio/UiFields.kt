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
     * What a test does in a field as a person would: type in it, or put the cursor at a place in what is typed. Each
     * is one step, and the field is drawn again after it: a Compose field puts the cursor only in the text it drew.
     */
    interface Hands {
        fun type(value: String)
        fun place(at: Int)
    }

    /**
     * A text field: what is typed in it, its [hint] (what it shows while it is empty; empty once something is typed),
     * what a screen reader calls it, where the cursor is in it (null when the field does not have the cursor), and
     * where the field is on screen.
     */
    class Field(
        val text: String,
        val hint: String,
        val description: String,
        val cursor: Int?,
        val bounds: Rect,
        private val hands: Hands,
    ) {
        /** Whether the field has the cursor. */
        val focused: Boolean get() = cursor != null

        /** Puts [value] in the field in place of what was there, the cursor after it, as typing it would. */
        fun type(value: String) = hands.type(value)

        /** Puts the cursor [at] that place in what is typed (once it is drawn), as a tap there would. */
        fun place(at: Int) = hands.place(at)
    }

    /** Every visible text field under [root], in drawing order. */
    @JvmStatic fun all(root: View): List<Field> = mutableListOf<Field>().also { out ->
        UiNodes.walk(root, { _, _ -> }) { view -> if (view is EditText) out += field(view) }
    }

    private fun field(view: EditText): Field {
        val hands = object : Hands {
            override fun type(value: String) {
                view.setText(value)
                view.setSelection(value.length)
            }

            override fun place(at: Int) = view.setSelection(at)
        }
        val hint = if (view.text.isEmpty()) view.hint?.toString().orEmpty() else ""
        val description = view.contentDescription?.toString().orEmpty()
        val cursor = if (view.hasFocus()) view.selectionStart else null
        return Field(view.text.toString(), hint, description, cursor, UiNodes.screenBounds(view), hands)
    }
}
