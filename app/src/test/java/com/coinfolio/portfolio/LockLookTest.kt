package com.coinfolio.portfolio

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.LockDelay
import com.coinfolio.portfolio.ui.security.LockScreen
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
 * What is seen of the locked app (LockScreen), and «Безопасность» with the lock on and on a phone without a screen lock
 * of its own, as recorded in lock/, in both themes and languages. «Безопасность» with the lock off is among the pages
 * of PageLookTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LockLookTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val lock get() = AppContainer.of(activity).appLock

    @After fun close() {
        AppLanguage.use(false)
        AuroraTheme.setMode(activity, "light")
        compose.waitForIdleIfShown()
        controller.close()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    private fun secured(on: Boolean) =
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(on)

    private fun lockScreen(why: String?): View =
        ComposeView(activity).apply { setContent { LockScreen(AuroraTheme.palette(activity), why) {} } }

    /** The page in the colours of the theme, as the app shows it. */
    private fun page(): View {
        val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
        val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        kit.setPalette(AuroraTheme.palette(activity))
        return LinearLayout(activity).apply {
            setBackgroundColor(AuroraTheme.palette(activity).background)
            addPart(SecurityScreen(activity, kit) {}.part())
        }
    }

    private fun drawn(view: View): Bitmap {
        activity.setContentView(view)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        compose.waitForIdleIfShown()
        val root = activity.findViewById<View>(android.R.id.content)
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    @Test fun theLockIsDrawnAsRecorded() {
        val wrong = mutableListOf<String>()
        for ((theme, english) in listOf("light" to false, "dark" to false, "light" to true)) {
            AppLanguage.use(english)
            AuroraTheme.setMode(activity, theme)
            AuroraTheme.applyThemeResource(activity)
            val scenes = mapOf<String, () -> View>(
                "locked" to { lockScreen(null) },
                "refused" to { lockScreen(if (english) "Too many attempts" else "Слишком много попыток") },
                "page-on" to {
                    secured(true)
                    lock.delay = LockDelay.FIVE
                    lock.choose(true)
                    page()
                },
                "page-impossible" to {
                    secured(false)
                    page()
                },
            )
            for ((scene, view) in scenes) {
                compare("$theme-${if (english) "en" else "ru"}-$scene", drawn(view()))?.let(wrong::add)
            }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to lock/.
        assertEquals("Not drawn as recorded", emptyList<String>(), wrong)
    }

    /** Whether [picture] is the one recorded as [name]: what is wrong, or null. */
    private fun compare(name: String, picture: Bitmap): String? {
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "$name.png")).use { picture.compress(Bitmap.CompressFormat.PNG, FULL, it) }
        }
        val recorded = javaClass.classLoader!!.getResourceAsStream("lock/$name.png")
            ?.use { BitmapFactory.decodeStream(it) }
            ?: return "$name: not recorded"
        val differs = DrawnPictures.keepIfDifferent("LockLookTest-$name", recorded, picture) != null
        return if (differs) "$name: drawn differently" else null
    }

    private companion object {
        const val FULL = 100
        const val DRAIN_MS = 500L
    }
}
