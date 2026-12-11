package com.coinfolio.portfolio

import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * A question drawn by Compose (KitDialog, made by AccountDialogs.question) acts as the platform's AlertDialog did: a
 * tap on a button tells its listener and then closes the dialog, back and a tap outside close one that can be
 * cancelled, a button that cannot be used is muted and does nothing, it says the texts the app gives it in the app's
 * language, a screen reader hears its title as a heading and its buttons as buttons, and the account keeps it to
 * close it. How it looks is DialogFrameLookTest's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the colour of a button can be read
class KitDialogTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val said = mutableListOf<String>()

    @Before fun russian() {
        I18n.use(false)
        kit.setPalette(AuroraTheme.light())
    }

    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /**
     * [russian] in the language the app shows: the app gives a dialog its texts so (from its resources), and the
     * dialog says them as given.
     */
    private fun appText(russian: String): String = I18n.tr(russian) ?: russian

    /** «Удалить покупку?» with «Отмена» and «Удалить», each telling [said] what happened, shown. */
    private fun question(cancelable: Boolean = true): KitDialog {
        val dialog = dialogs.question().setTitle(appText(QUESTION)).setMessage(appText(QUESTION_TEXT))
            .setNegativeButton(appText("Отмена"), null)
            .setPositiveButton(appText("Удалить")) { shown, which ->
                said += "tap $which ${(shown as KitDialog).isShowing}"
            }
            .setCancelable(cancelable)
            .setOnCancelListener { said += "cancel" }
            .setOnDismissListener { said += "close" }
            .show()
        settle()
        return dialog
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends, and lets Compose show its last change. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    @Test fun aTapTellsTheButtonsListenerOnTheNextTurnAndThenClosesTheDialog() {
        val dialog = question()

        assertTrue(UiDialogs.positive(dialog).press())
        assertEquals("nothing is told before the main thread's next turn", emptyList<String>(), said)
        settle()

        assertEquals(listOf("tap ${DialogInterface.BUTTON_POSITIVE} true", "close"), said)
        assertFalse(dialog.isShowing)
    }

    @Test fun aButtonWithoutAListenerClosesTheDialog() {
        val dialog = question()

        UiDialogs.negative(dialog).press()
        settle()

        assertEquals(listOf("close"), said)
        assertFalse(dialog.isShowing)
    }

    @Test fun aButtonItDoesNotOfferIsReadAsNotShownLikeAPlatformDialogs() {
        val message = dialogs.question().setTitle("Coinfolio").setMessage(QUESTION_TEXT)
            .setPositiveButton("Закрыть", null).show()
        settle()
        val platform = dialogs.builder(activity).setTitle("Coinfolio").setMessage(QUESTION_TEXT)
            .setPositiveButton("Закрыть", null).show()
        shadowOf(Looper.getMainLooper()).idle()

        for (dialog in listOf(message, platform)) {
            assertTrue(UiDialogs.positive(dialog).shown)
            assertFalse(UiDialogs.negative(dialog).shown)
            assertFalse(UiDialogs.neutral(dialog).shown)
        }
        val missing = runCatching { UiDialogs.negative(message).press() }.exceptionOrNull()
        assertEquals("No button ${DialogInterface.BUTTON_NEGATIVE} in $message: it shows no such button",
            missing?.message)
        assertTrue(message.isShowing)
    }

    @Test fun backAndATapOutsideCancelADialogThatCanBeCancelled() {
        val dialog = question()
        assertTrue("a tap outside closes it", shadowOf(dialog).isCancelableOnTouchOutside)

        dialog.onBackPressed()
        settle()

        assertEquals(listOf("cancel", "close"), said)
        assertFalse(dialog.isShowing)
    }

    @Test fun aDialogThatCannotBeCancelledStaysOnBackAndATapOutside() {
        val dialog = question(cancelable = false)
        assertFalse("a tap outside leaves it", shadowOf(dialog).isCancelableOnTouchOutside)

        dialog.onBackPressed()
        settle()

        assertTrue(dialog.isShowing)
        assertEquals(emptyList<String>(), said)
    }

    @Test fun aButtonThatCannotBeUsedIsMutedAndDoesNothingUntilItCanBeUsedAgain() {
        val dialog = question()
        assertEquals("in the accent while it can be used", kit.accent, inkOf(dialog))

        dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, false)
        settle()
        val muted = UiDialogs.positive(dialog)
        muted.press()
        settle()

        assertFalse(muted.enabled)
        assertEquals("muted while it cannot be used", kit.muted, inkOf(dialog))
        assertTrue(dialog.isShowing)
        assertEquals(emptyList<String>(), said)

        dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, true)
        settle()
        assertTrue(UiDialogs.positive(dialog).enabled)
        assertEquals(kit.accent, inkOf(dialog))
    }

    /**
     * A button given an action of its own runs it at once on the tap and leaves the dialog open, as a listener set on
     * AlertDialog's own button (getButton(which).setOnClickListener) does: a form checks what was typed there.
     */
    @Test fun aButtonWithAnActionOfItsOwnRunsItAndLeavesTheDialogOpenAsAPlatformDialogs() {
        val drawn = question()
        drawn.setButtonAction(DialogInterface.BUTTON_POSITIVE) { said += "check" }
        val platform = dialogs.builder(activity).setTitle(QUESTION).setMessage(QUESTION_TEXT)
            .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ -> said += "tap" }
            .setOnDismissListener { said += "close" }.create()
        platform.setOnShowListener {
            platform.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { said += "check" }
        }
        dialogs.show(platform)
        shadowOf(Looper.getMainLooper()).idle()

        for (dialog in listOf(drawn, platform)) {
            said.clear()
            assertTrue(UiDialogs.positive(dialog).press())
            assertEquals("the action, at once", listOf("check"), said)
            settle()
            assertEquals("no listener told, nothing closed", listOf("check"), said)
            assertTrue(dialog.isShowing)
        }
    }

    /** The action closes the dialog itself once what was typed is right. */
    @Test fun anActionClosesTheDialogItself() {
        val dialog = question()
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) { dialog.dismiss() }

        UiDialogs.positive(dialog).press()
        settle()

        assertEquals(listOf("close"), said)
        assertFalse(dialog.isShowing)
    }

    /** A button that cannot be used, as «Подключить» while a key is checked, does not run its action. */
    @Test fun aButtonThatCannotBeUsedDoesNotRunItsAction() {
        val dialog = question()
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) { said += "check" }
        dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, false)
        settle()

        UiDialogs.positive(dialog).press()
        settle()

        assertEquals(emptyList<String>(), said)
        assertTrue(dialog.isShowing)
    }

    @Test fun inEnglishItSaysTheTextsItIsGivenInEnglish() {
        I18n.use(true)

        val dialog = question()

        assertEquals("Delete purchase?", UiDialogs.title(dialog))
        assertEquals("Cancel", UiDialogs.negative(dialog).text)
        assertEquals("Delete", UiDialogs.positive(dialog).text)
        assertEquals(I18n.tr(QUESTION_TEXT), UiDialogs.message(dialog))
        assertTrue(UiDialogs.message(dialog)!!.startsWith("The purchase"))
    }

    @Test fun aScreenReaderHearsTheTitleAsAHeadingAndTheButtonsAsButtons() {
        val dialog = question()
        val root = dialog.window!!.decorView

        assertEquals("the window is named by its title", QUESTION, dialog.window!!.attributes.title.toString())
        val headings = mutableListOf<String>()
        UiNodes.walk(root, { _, node ->
            if (node.config.getOrNull(SemanticsProperties.Heading) != null) {
                headings += node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ")
            }
        }) { }
        assertEquals(listOf(QUESTION), headings)
        val controls = UiNodes.all(root).map { "${it.description} ${it.button} ${it.enabled}" }
        assertEquals(listOf("Отмена true true", "Удалить true true"), controls)
    }

    @Test fun itLeavesTheKeyboardAsItWasAndTheAccountKeepsItToCloseIt() {
        val dialog = question()

        val flags = dialog.window!!.attributes.flags
        assertTrue(flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM != 0)
        assertTrue(dialogs.anyShowing())
        dialogs.dismissAll()
        settle()
        assertFalse(dialog.isShowing)
        assertEquals(listOf("close"), said)
    }

    /** The one colour the positive button's label is drawn in (its pixels apart from the card's). */
    private fun inkOf(dialog: KitDialog): Int {
        val root = dialog.window!!.decorView
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(picture))
        val at = IntArray(2).also { root.getLocationOnScreen(it) }
        val box = Rect(UiDialogs.positive(dialog).bounds).apply { offset(-at[0], -at[1]) }
        val card = picture.getPixel(box.left, box.top)
        val counts = HashMap<Int, Int>()
        for (y in box.top until box.bottom) {
            for (x in box.left until box.right) {
                val pixel = picture.getPixel(x, y)
                if (pixel != card) counts.merge(pixel, 1, Int::plus)
            }
        }
        return counts.maxBy { it.value }.key
    }

    private companion object {
        const val QUESTION = "Удалить покупку?"
        const val QUESTION_TEXT = "Покупка будет удалена с телефона и из облака. Восстановление — из JSON-копии."
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
