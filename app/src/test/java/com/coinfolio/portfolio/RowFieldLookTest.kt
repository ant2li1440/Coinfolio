package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.KitFieldFit
import com.coinfolio.portfolio.ui.kit.KitFieldLook
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitFormField
import com.coinfolio.portfolio.ui.kit.KitFormFieldLook
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A value in a row of the purchase form, drawn by Compose (KitFormField), is drawn as the row's EditText drew it
 * (PurchaseForm.formField made a NumberField: 15sp, Gravity.RIGHT, 4dp above and below, at least 48dp, no background).
 * The two are drawn one under the other, as wide, and compared pixel for pixel: what fits ends at the right edge,
 * fractions of a pixel and all, on the same baseline. So too with the largest type on Android 14, where Compose's text
 * field (at least ten letters wide) is wider than the row's place and lays the line out a pixel lower; and after the
 * field was measured wider first, as a dialog measures it. A value wider than its place shows its start without the
 * cursor, as the EditText showed what the form filled in, and its end while it is typed. The hint of an empty value
 * shows where the EditText showed it, and its start where it is wider than its place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class RowFieldLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val kit = ViewKit(activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)),
        CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** In Russian: the date's hint as the form shows it. */
    @Before fun russian() {
        AppLanguage.use(false)
    }

    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** The row's EditText as PurchaseForm made it, showing [text] (its [hint] while empty); its cursor not drawn. */
    private fun editText(text: String, hint: String): EditText = NumberField(activity).apply {
        setSingleLine(true)
        textSize = ROW_SP
        setTextColor(kit.ink)
        setHintTextColor(kit.muted)
        gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
        setPadding(0, kit.dp(ENDS_DP), 0, kit.dp(ENDS_DP))
        minimumHeight = kit.dp(LEAST_DP)
        setBackgroundColor(Color.TRANSPARENT)
        isCursorVisible = false
        setText(text)
        setHint(hint)
    }

    /**
     * The value drawn by Compose holding [state], as the purchase form's row draws it (KitFormField in the row's
     * look), or ([unseenCursor]) the same field with its cursor drawn in the page's colour, where the field has the
     * cursor and the EditText's is not drawn. It asks for the text keyboard (the keyboard does not change how the
     * field is drawn).
     */
    private fun composed(state: KitFieldState, hint: String, unseenCursor: Boolean): ComposeView {
        val words = KitFieldWords(hint, "x")
        val row = kit.formFieldLook(KitFieldFit.ROW)
        val field = row.field
        val unseen = KitFieldLook(field.ink, field.muted, PAGE, field.surface, KitFieldFit.ROW)
        val look = if (unseenCursor) KitFormFieldLook(row.muted, unseen) else row
        return ComposeView(activity).apply { setContent { KitFormField(null, state, words, look, KitKeyboard.TEXT) } }
    }

    /** Runs what Compose and the main thread have due. */
    private fun settle() {
        repeat(SETTLE_PASSES) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdleIfShown()
        }
    }

    /** The EditText and the field, one under the other, each [width] wide (first [first] wide, then [width]). */
    private class Shown(
        val page: LinearLayout,
        val edit: EditText,
        val field: ComposeView,
        val state: KitFieldState,
    )

    private fun shown(text: String, width: Int, hint: String = "", first: Int = width, cursor: Boolean = false): Shown {
        val page = LinearLayout(activity)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(PAGE)
        val edit = editText(text, hint)
        val state = KitFieldState(text)
        val field = composed(state, hint, unseenCursor = cursor)
        page.addView(edit, LinearLayout.LayoutParams(first, LinearLayout.LayoutParams.WRAP_CONTENT))
        page.addView(field, LinearLayout.LayoutParams(first, LinearLayout.LayoutParams.WRAP_CONTENT))
        activity.setContentView(page)
        settle()
        if (first != width) {
            edit.layoutParams = LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT)
            field.layoutParams = LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT)
            settle()
        }
        return Shown(page, edit, field, state)
    }

    /** Asserts that [pair]'s field is as wide and high as its EditText and drawn as it, pixel for pixel. */
    private fun assertDrawnAlike(what: String, pair: Shown) {
        val edit = pair.edit
        val field = pair.field
        assertEquals("$what: as wide", edit.width, field.width)
        assertEquals("$what: as high", edit.height, field.height)
        val page = Bitmap.createBitmap(pair.page.width, pair.page.height, Bitmap.Config.ARGB_8888)
        pair.page.draw(Canvas(page))
        val drawnEdit = Bitmap.createBitmap(page, 0, edit.top, edit.width, edit.height)
        val drawnField = Bitmap.createBitmap(page, 0, field.top, field.width, field.height)
        assertTrue("$what: something is drawn", inked(drawnEdit))
        val kept = DrawnPictures.keepIfDifferent("RowFieldLookTest-$what", drawnEdit, drawnField)
        assertEquals("$what: drawn as the EditText drew it", null, kept)
    }

    private fun inked(drawn: Bitmap): Boolean {
        for (y in 0 until drawn.height) for (x in 0 until drawn.width) if (drawn.getPixel(x, y) != PAGE) return true
        return false
    }

    @Test fun aValueEndsWhereItsEditTextEndedIt() {
        for (width in WIDTHS) for (text in VALUES) assertDrawnAlike("$text-$width", shown(text, width))
    }

    @Test fun theHintOfAnEmptyValueShowsWhereItsEditTextShowedIt() {
        for (width in WIDTHS) assertDrawnAlike("hint-$width", shown("", width, hint = DATE_HINT))
    }

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun withTheLargestTypeOnAndroid14AValueEndsWhereItsEditTextEndedIt() {
        for (width in WIDTHS) for (text in VALUES) assertDrawnAlike("200-$text-$width", shown(text, width))
    }

    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun withTheLargestTypeOnAndroid14TheHintShowsWhereItsEditTextShowedIt() {
        for (width in WIDTHS) assertDrawnAlike("200-hint-$width", shown("", width, hint = DATE_HINT))
    }

    /**
     * As in the form with the largest type: today's date, a pixel wider than its place, is measured a pixel wider
     * first, as the dialog measures it, and a date as wide as the place is typed over it. That date still ends where
     * the EditText ended it (Compose's text field would scroll it a pixel too far, by where it scrolled before).
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun measuredWiderFirstADateTypedOverStillEndsWhereItsEditTextEndedIt() {
        val pair = shown(WIDE_DAY, DATE_WIDTH, first = DATE_WIDTH + 1)
        for (field in UiFields.all(pair.page)) field.type(DAY)
        settle()
        assertEquals("Typed in both", listOf(DAY, DAY), UiFields.all(pair.page).map { it.text })
        assertEquals("The date is as wide as its place", DATE_WIDTH, pair.edit.layout.getLineWidth(0).toInt())
        assertDrawnAlike("200-wider-first", pair)
    }

    /** A date a pixel wider than its place with the largest type: its start shows, as the EditText showed it. */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun aValueWiderThanItsPlaceShowsItsStartWithoutTheCursor() {
        val pair = shown(WIDE_DAY, DATE_WIDTH)
        assertTrue("The date is wider than its place", pair.edit.layout.getLineWidth(0) > DATE_WIDTH)
        assertDrawnAlike("200-wide-start", pair)
    }

    /** Typed, with the cursor after it, a date wider than its place shows its end, as the EditText showed it. */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w393dp-h1600dp-xxhdpi")
    @Test
    fun aValueWiderThanItsPlaceShowsItsEndWhileTyped() {
        val pair = shown(WIDE_DAY, DATE_WIDTH, cursor = true)
        pair.edit.requestFocus()
        pair.edit.setSelection(WIDE_DAY.length)
        settle()
        pair.state.takeCursorAtEnd()
        settle()
        assertTrue("The field has the cursor", pair.state.hasCursor)
        assertDrawnAlike("200-wide-end", pair)
    }

    private companion object {
        const val ANDROID_14 = 34
        const val LARGEST_TYPE = 2f
        const val SETTLE_PASSES = 3
        const val ROW_SP = 15f
        const val ENDS_DP = 4
        const val LEAST_DP = 48

        /** The page under both, a colour neither draws. */
        val PAGE = Color.rgb(250, 247, 240)

        /** The places a row's value has on a phone: the date beside its calendar, and the other values. */
        val WIDTHS = listOf(432, 508)
        const val DATE_WIDTH = 432

        const val DAY = "15-03-2026"
        const val WIDE_DAY = "08-12-2026"
        const val DATE_HINT = "ДД-ММ-ГГГГ"
        val VALUES = listOf("50000.0", "0.1", "5010.0", "6000.0", "1", DAY)
    }
}
