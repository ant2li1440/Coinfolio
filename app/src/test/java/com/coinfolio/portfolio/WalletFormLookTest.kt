package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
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
import org.robolectric.shadows.ShadowDialog

/**
 * What the form that follows an address shows, and the question of the network of an address that may be a private key,
 * pixel for pixel as the app shows them, in the light theme in Russian and the dark one in English. No field has the
 * cursor. Recorded in wallet-form/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class WalletFormLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val session = AccountSession(activity) { null }
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val host = object : WalletsHost {
        override fun amountsHidden() = false
        override fun colors() = ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative)
        override fun buttonLook() = kit.pageButtonLook(0)
        override fun formLook() = kit.formLook()
        override fun motion() = kit.motion()
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun showForm(dialog: Dialog) = dialogs.showForm(dialog)
        override fun sessionScope() = session.scope()
        override fun redraw() = Unit
        override fun forms() = FormMemory()
    }

    @Before fun russian() = AppLanguage.use(false)

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    /** Runs what is due, with the clock moved on so the form's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Opens the form in [theme], on a phone in a hand, its window drawn after each layout; then asks the network. */
    private fun open(network: Boolean, theme: String): Dialog {
        dialogs.dismissAll()
        ShadowDialog.reset()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
        WalletForms(activity, host, {}, {}).follow(Wallet.OTHER)
        WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
        settle()
        if (network) {
            val form = ShadowDialog.getLatestDialog()
            UiFields.all(form.window!!.decorView).first().type(ADDRESS)
            UiDialogs.positive(form).press()
            settle()
            WindowFrames.drawAfterLayout(ShadowDialog.getLatestDialog().window!!)
            settle()
        }
        return ShadowDialog.getLatestDialog()
    }

    /** The window of the dialog, no field with the cursor. */
    private fun capture(dialog: Dialog): Bitmap {
        val root = dialog.window!!.decorView
        root.findFocus()?.clearFocus()
        settle()
        assertTrue("No field has the cursor", UiFields.all(root).all { it.cursor == null })
        return drawn(root)
    }

    /** The form's window, drawn as it is on screen. */
    private fun drawn(root: View): Bitmap {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(root.left, root.top, root.right, root.bottom)
        shadowOf(Looper.getMainLooper()).idle()
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    /** Holds [drawn] against its recorded picture [name]: what is wrong, or null. */
    private fun compare(name: String, drawn: Bitmap, out: File?): String? {
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("$FOLDER/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("WalletFormLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            for (network in listOf(false, true)) {
                val name = "$theme-${if (english) "en" else "ru"}-${if (network) "network" else "follow"}"
                compare(name, capture(open(network, theme)), out)?.let { wrong += it }
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to wallet-form/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    private companion object {
        const val ADDRESS = "0x2f7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"

        /** Where the pictures are recorded: one for each dialog, look and language, as `light-ru-follow.png`. */
        const val FOLDER = "wallet-form"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L

        val RUNS = listOf("light" to false, "dark" to true)
    }
}
