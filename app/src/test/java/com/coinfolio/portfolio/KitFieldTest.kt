package com.coinfolio.portfolio

import android.graphics.drawable.ColorDrawable
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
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
import com.coinfolio.portfolio.ui.kit.KitKeyboard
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
import org.robolectric.annotation.GraphicsMode

/**
 * A form field drawn by Compose (KitField): a tap gives it the cursor after the text, as the first tap did in a
 * NumberField; given the cursor back after a redraw, it keeps the cursor where it was; what is typed is told on, and
 * only a new text; the hint shows while it is empty; a screen reader calls it by its name; a hidden field is as high
 * as the dots it shows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class KitFieldTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val typed = mutableListOf<String>()

    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /**
     * The field on its own, in Russian, saying [words] and asking for [keyboard], showing [text] in a state that
     * records what is typed. It is as high as it makes itself, at the top of the screen.
     */
    private fun show(
        text: String,
        keyboard: KitKeyboard = KitKeyboard.TEXT,
        words: KitFieldWords = WORDS,
    ): KitFieldState {
        AppLanguage.use(false)
        val state = KitFieldState(text) { typed += it }
        val look = KitFieldLook(INK, MUTED, ACCENT, ColorDrawable(SURFACE))
        val field = ComposeView(activity).apply {
            setContent { Box { KitField(state, words, look, keyboard = keyboard) } }
        }
        activity.setContentView(field)
        settle()
        return state
    }

    /** Runs what Compose and the main thread have due (the field moves the cursor in a post, as NumberField did). */
    private fun settle() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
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

    /** How high the field is, in pixels. */
    private fun height(): Int = field().fetchSemanticsNode().size.height

    /**
     * A hidden field is laid out by the dots it shows, as a password's EditText was: letters that need a higher font
     * (Chinese ones, from the system's fallback font) make it no higher than as many Latin ones, while a field showing
     * them grows. With large type (200%), where the line, not the field's least height, sets how high it is; and real
     * drawing, which lays the letters out in their fonts.
     */
    @Config(fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aHiddenFieldIsAsHighAsTheDotsItShows() {
        val heights = listOf(KitKeyboard.VISIBLE_PASSWORD, KitKeyboard.PASSWORD).map { keyboard ->
            listOf(LATIN, CHINESE).map { show(it, keyboard, NO_WORDS); height() }
        }
        assertTrue("Shown, the Chinese letters are higher: $heights", heights[0][1] > heights[0][0])
        assertEquals("Hidden, they are dots as high as any", heights[1][0], heights[1][1])
    }

    private companion object {
        val NO_WORDS = KitFieldWords("", "")
        const val LATIN = "abcd"
        const val CHINESE = "密码密码"
        val WORDS = KitFieldWords("Название или тикер", "Поиск по названию или тикеру актива")
        val INK = 0xff191713.toInt()
        val MUTED = VogueTheme.LIGHT_MUTED
        val ACCENT = 0xff781e2d.toInt()
        val SURFACE = 0xfffaf6ee.toInt()

        /** Where the text starts: the field's 12dp side, in pixels at xxhdpi. */
        const val TEXT_START_PX = 36f
    }
}
