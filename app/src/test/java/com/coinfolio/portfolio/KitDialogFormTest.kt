package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Rect
import android.os.Looper
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.KIT_DIALOG_FORM
import com.coinfolio.portfolio.ui.kit.KIT_DIALOG_TITLE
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

/**
 * A form drawn by Compose (KitDialog with a form, KitDialogForm) sits as the platform's AlertDialog put a view of its
 * own: its window as wide as AlertDialog's with a View as wide as the form, the form across all of it between the title
 * and the buttons, a tap on a button told as in any KitDialog, and the keyboard let open only for a form that takes
 * text. How it looks is DialogFrameLookTest's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class KitDialogFormTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val said = mutableListOf<String>()

    @Before fun russian() {
        AppLanguage.use(false)
        kit.setPalette(AuroraTheme.light())
    }

    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends, and lets Compose show its last change. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /** A form [wide] pixels across as it wraps (no wider than it may be), as high as a field; [typed] in when said. */
    private fun form(wide: Int, typed: Boolean = false) =
        DialogForms.room(activity, kit.formLook(), kit.dp(FIELD_DP), wide, typed)

    /** «Выберите монету» with [form] and two buttons, drawn by Compose, shown. */
    private fun drawn(form: DialogForm): KitDialog {
        val dialog = dialogs.question().setTitle("Выберите монету").setForm(form)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Продолжить") { shown, which -> said += "tap $which ${(shown as Dialog).isShowing}" }
            .setOnDismissListener { said += "close" }
            .show()
        settle()
        return dialog
    }

    /**
     * The width of the window AlertDialog shows «Выберите монету» in with a View of its own [wide] pixels across as it
     * wraps (an empty FrameLayout so wide at least) and as high as a field.
     */
    private fun platformWidth(wide: Int): Int {
        val form = FrameLayout(activity).apply {
            minimumWidth = wide
            minimumHeight = kit.dp(FIELD_DP)
        }
        val dialog = dialogs.builder(activity).setTitle("Выберите монету").setView(form)
            .setNegativeButton("Отмена", null).setPositiveButton("Продолжить", null)
            .show()
        settle()
        return dialog.window!!.decorView.width.also {
            dialogs.dismissAll()
            settle()
        }
    }

    /** Where the part tagged [tag] of [dialog] is on screen, all of it. */
    private fun part(dialog: Dialog, tag: String): Rect = UiNodes.tagged(dialog.window!!.decorView, tag, true).single()

    @Test fun theWindowIsAsWideAsAlertDialogsWithAViewAsWideAsTheForm() {
        val platform = WIDTHS.map { "$it: ${platformWidth(it)}" }
        val drawn = WIDTHS.map { wide ->
            "$wide: ${drawn(form(wide)).window!!.decorView.width}".also {
                dialogs.dismissAll()
                settle()
            }
        }

        assertEquals(platform, drawn)
        // As narrow as the window can be, as wide as the form, as wide as the screen.
        assertEquals(WIDTHS.size, platform.map { it.substringAfter(": ") }.distinct().size)
    }

    @Test fun theFormIsLaidOutAcrossTheDialogEvenWhenItWrapsNarrower() {
        val dialog = drawn(form(NARROW))

        val across = dialog.window!!.decorView.width
        assertTrue("A dialog wider than its form: $across", across > NARROW)
        assertEquals("The form's place across the dialog", across, DialogForms.place(dialog).width())
        assertEquals("What fills the form", across, part(dialog, DialogForms.ROOM).width())
    }

    @Test fun theFormIsRightUnderTheTitleAndAboveTheButtons() {
        val dialog = drawn(form(NARROW))

        val title = part(dialog, KIT_DIALOG_TITLE)
        val form = part(dialog, KIT_DIALOG_FORM)
        assertEquals("No gap under the title", title.bottom, form.top)
        assertEquals("As high as the form", kit.dp(FIELD_DP), form.height())
        assertTrue("The buttons under the form: $form", UiDialogs.positive(dialog).bounds.top >= form.bottom)
        assertEquals(listOf<String>(), DialogForms.texts(dialog))
    }

    @Test fun aTapOnAButtonOfAFormTellsItsListenerAndClosesTheDialog() {
        val dialog = drawn(form(NARROW))

        UiDialogs.positive(dialog).press()
        settle()

        assertFalse(dialog.isShowing)
        assertEquals(listOf("tap -1 true", "close"), said)
    }

    @Test fun aFormWithoutATextFieldLeavesTheKeyboardAsItWas() {
        val dialog = drawn(form(NARROW))

        assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM != 0)
    }

    @Test fun aFormWithATextFieldInItLetsTheKeyboardOpen() {
        val dialog = drawn(form(NARROW, typed = true))

        assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM == 0)
    }

    private companion object {
        const val FIELD_DP = 56
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        /** A form narrower than the window can be, pixels. */
        const val NARROW = 500

        /** Forms narrower than the window can be, between that and the screen, and wider than the screen. */
        val WIDTHS = listOf(NARROW, 1150, 5000)
    }
}
