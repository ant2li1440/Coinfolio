package com.coinfolio.portfolio

import android.os.Looper
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Where a form field puts the cursor when it gets it: after the text, as for the first tap; and at the place it is
 * given when it gets back the cursor it had before the screen was rebuilt ([NumberField.takeCursor]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NumberFieldTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @After fun close() {
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * A field with [text], laid out under another field that has the cursor, with the cursor's place in it put
     * [at] a place inside the text (where the field leaves it until it gets the cursor).
     */
    private fun field(text: String, at: Int): NumberField {
        val other = EditText(activity)
        val field = NumberField(activity).apply { setText(text) }
        activity.setContentView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(other)
                addView(field)
            },
        )
        idle()
        other.requestFocus()
        field.setSelection(at)
        idle()
        return field
    }

    @Test fun gettingTheCursorPutsItAfterTheText() {
        val field = field("bitcoin", at = 2)
        field.requestFocus()
        idle()
        assertTrue("The field has the cursor", field.hasFocus())
        assertEquals("The cursor is after the text", "bitcoin".length, field.selectionStart)
    }

    @Test fun gettingTheCursorBackKeepsItsPlace() {
        val field = field("bitcoin", at = 2)
        field.takeCursor(3)
        idle()
        assertTrue("The field has the cursor", field.hasFocus())
        assertEquals("The cursor is where it is put", 3, field.selectionStart)
        assertEquals("Nothing is selected", 3, field.selectionEnd)
    }

    @Test fun aPlaceOutsideTheTextIsKeptWithinIt() {
        val field = field("eth", at = 0)
        field.takeCursor(TOO_FAR)
        idle()
        assertEquals("eth".length, field.selectionStart)
    }

    private companion object {
        const val TOO_FAR = 10
    }
}
