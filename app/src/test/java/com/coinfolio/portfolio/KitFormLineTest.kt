package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.DialogFormColumn
import com.coinfolio.portfolio.ui.kit.FormEdges
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitLineText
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
 * A line of a form that changes as it is used (KitForm.line saying what a KitLineText holds: what a search is doing,
 * what is wrong): it says what it was last given, as given, and nothing at first or for null, a line high all the
 * while, as its TextView was. (The purchase form's line of what is wrong, which a screen reader says as it changes, is
 * tested with the form: PurchaseFormTest.whatIsWrongIsToldToAScreenReaderAsItComes.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text measured as on a device
class KitFormLineTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val kit = ViewKit(activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)),
        CoinLogoLoader(activity).apply { close() }) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    @Before fun russian() = AppLanguage.use(false)

    /** The activity goes and Compose finishes what it started (see InsightsScreenTest). */
    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /**
     * A line as the forms make one (12sp in ink, not bold), saying what [text] holds, alone in a form drawn by Compose
     * as a dialog draws one ([DialogFormColumn]) with nothing round it, at the top of a column, on screen: the form is
     * as high as the line.
     */
    private fun line(text: KitLineText): View {
        val part = KitForm.line(text, LINE_SP, FormTint(FormTone.INK), false)
        val fields = DialogForm(activity, listOf(part), kit.formLook(), FormEdges(0, 0))
        val form = ComposeView(activity).apply { setContent { DialogFormColumn(fields, { false }) } }
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(form)
        })
        shown()
        return form
    }

    /** Lets Compose show the line's last change: it shows one on its next frame. */
    private fun shown() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
    }

    private fun said(line: View): List<String> = UiNodes.texts(line).map { it.value }

    @Test fun aLineSaysWhatItWasLastGivenAndNothingAtFirst() {
        val text = KitLineText()
        val line = line(text)
        assertEquals(emptyList<String>(), said(line))
        assertEquals("", text.text)
        val empty = line.height
        assertTrue("A line high while it says nothing", empty > 0)
        text.setText("Ищем монеты…")
        shown()
        assertEquals(listOf("Ищем монеты…"), said(line))
        assertEquals("Ищем монеты…", text.text)
        assertEquals("As high as while it said nothing", empty, line.height)
        text.setText(null)
        shown()
        assertEquals(emptyList<String>(), said(line))
        assertEquals("", text.text)
        assertEquals(empty, line.height)
    }

    /**
     * A line says what it is given, as it is: the app gives it its texts in its language (from its resources), and
     * a text it is given in another (a name, a note the user wrote) is not changed on the way to the screen.
     */
    @Test fun inEnglishALineSaysWhatItIsGivenAsItIs() {
        AppLanguage.use(true)
        val text = KitLineText()
        val line = line(text)
        text.setText("Ищем монеты…")
        shown()
        assertEquals(listOf("Ищем монеты…"), said(line))
        assertEquals("Ищем монеты…", text.text)
    }

    private companion object {
        const val LINE_SP = 12
    }
}
