package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.wallets.HttpWalletTransport
import com.coinfolio.portfolio.data.wallets.connect.Protocol
import com.coinfolio.portfolio.data.wallets.connect.RelaySide
import com.coinfolio.portfolio.data.wallets.connect.TonBridge
import com.coinfolio.portfolio.data.wallets.connect.TonConnect
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletConnect
import com.coinfolio.portfolio.data.wallets.connect.WalletServers
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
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
 * The QR code for a wallet on another phone, found and read in the picture of the dialog as a camera would, on a phone
 * and on a small one, in both themes: it is the question whose answer the app waits for. Each code is of new keys, so
 * no picture of it is recorded.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing: the code is read from its pixels
class QrCodeLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private val session = AccountSession(activity) { null }
    private val connection = AppConnection(activity, TestWalletsHost(kit, dialogs, session))

    /** No bridge is asked: nobody answers the codes of this test. */
    @Before
    fun noBridge() = AppContainer.of(activity).replaceWalletServers(
        StandardTestDispatcher(),
        WalletServers(RelaySide().relay()) { url -> TonBridge(url, HttpWalletTransport()) },
    )

    /** Closes what the test opened and lets Compose finish (see InsightsScreenTest). */
    @After fun close() {
        dialogs.dismissAll()
        session.next()
        compose.waitForIdleIfShown()
        AuroraTheme.setMode(activity, "light")
        controller.pause().stop().destroy()
    }

    @Test fun theCodeIsReadFromTheScreenInBothThemes() {
        for (theme in listOf("light", "dark")) for (app in APPS) read(app, theme)
    }

    @Config(qualifiers = "w320dp-h480dp-hdpi")
    @Test
    fun theCodeIsReadFromASmallScreen() {
        for (app in APPS) read(app, "light")
    }

    private fun read(app: WalletApp, theme: String) {
        dialogs.dismissAll()
        AuroraTheme.setMode(activity, theme)
        kit.setPalette(AuroraTheme.palette(activity))
        connection.showCode(app, null)
        val dialog = ShadowDialog.getLatestDialog()
        WindowFrames.drawAfterLayout(dialog.window!!)
        settle()
        val picture = drawn(dialog)
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            val file = File(dir, "qr-$theme-${app.name.lowercase()}-${picture.width}.png")
            FileOutputStream(file).use { picture.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        }
        val said = FRAMES.firstNotNullOfOrNull { (scale, turn) -> seen(picture, scale, turn) }.orEmpty()
        val pending = AppContainer.of(activity).walletConnector.pending!!
        val asked = when (app.protocol) {
            is Protocol.WalletConnect -> WalletConnect(pending.keys, pending.began).uri()
            else -> "id=${TonConnect(pending.keys).box}"
        }
        assertTrue(said, said.contains(asked))
    }

    /** What the code in [picture] says, seen [scale] times as large and [turn]ed by so many degrees; null if unread. */
    private fun seen(picture: Bitmap, scale: Float, turn: Float): String? {
        val place = Matrix().apply {
            postScale(scale, scale)
            postRotate(turn)
        }
        val frame = Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, place, true)
        val pixels = IntArray(frame.width * frame.height)
        frame.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        val light = RGBLuminanceSource(frame.width, frame.height, pixels)
        return try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(light))).text
        } catch (ignored: ReaderException) {
            null
        }
    }

    /** Runs what is due, with the clock moved on so the dialog's motion ends. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The dialog's window, drawn as it is on screen. */
    private fun drawn(dialog: Dialog): Bitmap {
        val root: View = dialog.window!!.decorView
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    private companion object {
        val APPS = listOf(WalletApp.TONKEEPER, WalletApp.SAFEPAL, WalletApp.OKX, WalletApp.RABBY)

        /**
         * How a camera may see the code, one frame after another: ZXing cannot read about one code in thirty from a
         * single frame, and reads it from the next one, seen a little otherwise (tried on 1500 codes).
         */
        val FRAMES = listOf(1f to 0f, 0.75f to 0f, 0.6f to 3f, 0.45f to 7f, 0.55f to -5f)
        const val FULL = 100
        const val SETTLE_STEPS = 20
        const val STEP_MS = 100L
    }
}
