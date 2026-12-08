package com.coinfolio.portfolio

import android.graphics.drawable.ColorDrawable
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.coinfolio.portfolio.ui.kit.KitField
import com.coinfolio.portfolio.ui.kit.KitFieldLook
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A form field drawn by Compose (KitField): a tap gives it the cursor after the text, as the first tap did in a
 * NumberField; given the cursor back after a redraw, it keeps the cursor where it was; what is typed is told on, and
 * only a new text; the hint shows while it is empty; a screen reader calls it by its name.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class KitFieldTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val typed = mutableListOf<String>()

    @After fun close() {
        I18n.use(false)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The field on its own, in Russian, showing [text] in a state that records what is typed. */
    private fun show(text: String): KitFieldState {
        I18n.use(false)
        val state = KitFieldState(text) { typed += it }
        val look = KitFieldLook(INK, MUTED, ACCENT, ColorDrawable(SURFACE))
        activity.setContentView(ComposeView(activity).apply { setContent { KitField(state, WORDS, look) } })
        settle()
        return state
    }

    /** Runs what Compose and the main thread have due (the field moves the cursor in a post, as NumberField did). */
    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun field(): SemanticsNodeInteraction = compose.onNode(hasSetTextAction())

    private fun cursor(): TextRange = field().fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    private fun focused(): Boolean = field().fetchSemanticsNode().config[SemanticsProperties.Focused]

    @Test fun aTapPutsTheCursorAfterTheText() {
        show("bitcoin")
        // Just inside the text's start: Compose alone would put the cursor before the first letter.
        field().performTouchInput { click(Offset(TEXT_START_PX + 2f, centerY)) }
        settle()
        assertTrue("The field has the cursor", focused())
        assertEquals(TextRange("bitcoin".length), cursor())
    }

    @Test fun theCursorGivenBackStaysWhereItWas() {
        val state = show("bitcoin")
        compose.runOnIdle { state.edit(TextFieldValue("bitcoin", TextRange(2))) }
        compose.runOnIdle { state.takeCursor() }
        settle()
        assertTrue("The field has the cursor", focused())
        assertTrue(state.hasCursor)
        assertEquals(TextRange(2), cursor())
    }

    @Test fun whatIsTypedIsToldOnButNotAMoveOfTheCursor() {
        show("")
        field().performTextReplacement("eth")
        settle()
        field().performSemanticsAction(SemanticsActions.SetSelection) { it(1, 1, false) }
        settle()
        assertEquals(listOf("eth"), typed)
        assertEquals(TextRange(1), cursor())
    }

    @Test fun theHintShowsWhileTheFieldIsEmpty() {
        show("")
        compose.onNode(hasText(WORDS.hint), useUnmergedTree = true).assertExists()
        field().performTextReplacement("btc")
        settle()
        compose.onNode(hasText(WORDS.hint), useUnmergedTree = true).assertDoesNotExist()
        val said = field().fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        assertEquals(listOf(WORDS.spoken), said)
    }

    private companion object {
        val WORDS = KitFieldWords("Название или тикер", "Поиск по названию или тикеру актива")
        val INK = 0xff191713.toInt()
        val MUTED = 0xff5f6880.toInt()
        val ACCENT = 0xff781e2d.toInt()
        val SURFACE = 0xfffaf6ee.toInt()

        /** Where the text starts: the field's 12dp side, in pixels at xxhdpi. */
        const val TEXT_START_PX = 36f
    }
}
