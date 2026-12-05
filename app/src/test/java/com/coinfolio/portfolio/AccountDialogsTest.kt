package com.coinfolio.portfolio

import android.app.AlertDialog
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** The account's dialogs: translated, kept in one list, styled by role, restyled and closed together. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AccountDialogsTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private var hidden = false
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.light()) }
    private val dialogs = AccountDialogs(activity, kit, motion) { hidden }

    @After fun russian() = I18n.use(false)

    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    @Test fun textsAreTranslatedAndEveryDialogIsKeptUntilClosed() {
        I18n.use(true)
        val shown = dialogs.builder().setTitle("Закрыть").setPositiveButton("Закрыть", null).show()
        idle()
        assertEquals("Close", shadowOf(shown).title)
        assertEquals("Close", shown.getButton(AlertDialog.BUTTON_POSITIVE).text)
        val created = dialogs.builder().setMessage("Закрыть").create()
        assertEquals(listOf<Any>(shown, created), dialogs.accountDialogs)
        assertTrue(dialogs.anyShowing())
        dialogs.dismissAll()
        assertFalse(shown.isShowing)
        assertTrue(dialogs.accountDialogs.isEmpty())
        assertFalse(dialogs.anyShowing())
    }

    @Test fun buttonsTakeTheAccentAndAComfortableHeight() {
        val dialog = dialogs.builder().setPositiveButton("Да", null).setNegativeButton("Нет", null).show()
        idle()
        for (id in intArrayOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE)) {
            val button = dialog.getButton(id)
            assertEquals(kit.accent, button.currentTextColor)
            assertEquals(kit.dp(48), button.minHeight)
        }
        assertEquals(dialog, ShadowAlertDialog.getLatestAlertDialog())
    }

    private fun page(): Pair<LinearLayout, List<TextView>> {
        val page = LinearLayout(activity)
        val loss = TextView(activity).apply { tag = "aurora.negative" }
        val gain = TextView(activity).apply { setTextColor(0xff258665.toInt()) }
        val plain = TextView(activity)
        val field = EditText(activity)
        listOf(loss, gain, plain, field).forEach(page::addView)
        return page to listOf(loss, gain, plain, field)
    }

    @Test fun viewsAreColouredByRoleAndGainsAreMutedWhileAmountsAreHidden() {
        val (page, views) = page()
        val (loss, gain, plain, field) = views
        dialogs.show(dialogs.builder().setView(page).create())
        idle()
        assertEquals(kit.negative, loss.currentTextColor)
        assertEquals(kit.positive, gain.currentTextColor)
        assertEquals(kit.ink, plain.currentTextColor)
        assertEquals(kit.ink, field.currentTextColor)
        assertEquals(kit.muted, (field as EditText).currentHintTextColor)
        hidden = true
        dialogs.restyle()
        assertEquals(kit.muted, loss.currentTextColor)
    }

    @Test fun aThemeChangeRestylesTheDialogsOnScreen() {
        val (page, views) = page()
        dialogs.show(dialogs.builder().setView(page).create())
        idle()
        val light = kit.ink
        kit.setPalette(AuroraTheme.dark())
        dialogs.restyle()
        assertTrue("The palettes differ", light != kit.ink)
        assertEquals(kit.ink, views[2].currentTextColor)
    }

    @Test fun aFormFillsTheScreenAndShrinksForTheKeyboard() {
        val form = dialogs.builder().setView(LinearLayout(activity)).create()
        dialogs.showForm(form)
        idle()
        val attributes = form.window!!.attributes
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attributes.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, attributes.height)
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
        assertTrue(dialogs.accountDialogs.contains(form))
    }
}
