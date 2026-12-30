package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.wallets.ScanActions
import com.coinfolio.portfolio.ui.wallets.ScanScreen
import com.coinfolio.portfolio.ui.wallets.ScanState
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The screen that reads an address, over a grey picture in place of the camera's, as recorded in scan/: looking, a code
 * refused, the camera not allowed, and the camera that did not start; in Russian and in English.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScanLookTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    @After fun close() {
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        controller.close()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun drawn(state: ScanState): Bitmap {
        activity.setContentView(
            ComposeView(activity).apply {
                setContent {
                    ScanScreen(state, ScanActions({}, {}, {})) { View(activity).apply { setBackgroundColor(GREY) } }
                }
            },
        )
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        compose.waitForIdleIfShown()
        val root = activity.findViewById<View>(android.R.id.content)
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    @Test fun theScreenIsDrawnAsRecorded() {
        val wrong = mutableListOf<String>()
        for (english in listOf(false, true)) {
            AppLanguage.use(english)
            val scenes = mapOf(
                "looking" to ScanState(allowed = true),
                "secret" to ScanState(allowed = true, refused = R.string.scan_a_secret),
                "not-allowed" to ScanState(),
                "failed" to ScanState(allowed = true, failed = true),
            )
            for ((scene, state) in scenes) {
                compare("${if (english) "en" else "ru"}-$scene", drawn(state))?.let(wrong::add)
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to scan/.
        assertEquals("Not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Whether [picture] is the one recorded as [name]: what is wrong, or null. */
    private fun compare(name: String, picture: Bitmap): String? {
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "$name.png")).use { picture.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        }
        val recorded = javaClass.classLoader!!.getResourceAsStream("scan/$name.png")
            ?.use { BitmapFactory.decodeStream(it) }
            ?: return "$name: not recorded"
        val differs = DrawnPictures.keepIfDifferent("ScanLookTest-$name", recorded, picture) != null
        return if (differs) "$name: drawn differently" else null
    }

    private companion object {
        const val FULL = 100
        const val DRAIN_MS = 500L
        val GREY = 0xFF9A9A9A.toInt()
    }
}
