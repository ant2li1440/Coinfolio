package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
 * A form drawn by Compose (KitDialog with a view of its own, KitDialogForm) sits as the platform's AlertDialog put
 * one: its window as wide as AlertDialog's with the same form, the form across all of it and found where AlertDialog
 * keeps it, a tap on a button told as in any KitDialog, and the keyboard let open only for a form that takes text.
 * How it looks is DialogFrameLookTest's.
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
        I18n.use(false)
        kit.setPalette(AuroraTheme.light())
    }

    @After fun close() {
        dialogs.dismissAll()
        I18n.use(false)
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends, and lets Compose show its last change. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /**
     * A form [wide] pixels across as it wraps (no wider than it may be), as high as a field, with [inside] filling it
     * (an empty FrameLayout wraps to nothing).
     */
    private fun form(wide: Int, inside: View = FrameLayout(activity)) = FrameLayout(activity).apply {
        minimumWidth = wide
        minimumHeight = kit.dp(FIELD_DP)
        addView(inside, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** «Выберите монету» with [form] and two buttons, drawn by Compose, shown. */
    private fun drawn(form: View): KitDialog {
        val dialog = dialogs.question().setTitle("Выберите монету").setView(form)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Продолжить") { shown, which -> said += "tap $which ${(shown as Dialog).isShowing}" }
            .setOnDismissListener { said += "close" }
            .show()
        settle()
        return dialog
    }

    /** The width of the window AlertDialog shows «Выберите монету» with [form] in. */
    private fun platformWidth(form: View): Int {
        val dialog = dialogs.builder(activity).setTitle("Выберите монету").setView(form)
            .setNegativeButton("Отмена", null).setPositiveButton("Продолжить", null)
            .show()
        settle()
        return dialog.window!!.decorView.width.also {
            dialogs.dismissAll()
            settle()
        }
    }

    @Test fun theWindowIsAsWideAsAlertDialogsWithTheSameForm() {
        val platform = WIDTHS.map { "$it: ${platformWidth(form(it))}" }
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
        val inside = FrameLayout(activity)
        val form = form(NARROW, inside)
        val dialog = drawn(form)

        val across = dialog.window!!.decorView.width
        assertTrue("A dialog wider than its form: $across", across > NARROW)
        assertEquals("The form across the dialog", across, form.width)
        assertEquals("What fills the form", across, inside.width)
    }

    @Test fun theFormIsFoundWhereAlertDialogKeepsAViewOfItsOwn() {
        val form = form(NARROW)
        val dialog = drawn(form)

        assertSame(form, dialog.findViewById<ViewGroup>(android.R.id.custom).getChildAt(0))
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
        val field = object : View(activity) {
            override fun onCheckIsTextEditor() = true
        }
        val dialog = drawn(form(NARROW, FrameLayout(activity).apply { addView(field) }))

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
