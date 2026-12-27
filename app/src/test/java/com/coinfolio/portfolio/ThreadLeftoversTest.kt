package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Rect
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.coinfolio.portfolio.domain.UserTexts
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A thread one test leaves at work does not take the screen from the test after it. The thread here asks for a text
 * of code without a Context (UserTexts) all the time, as a logo's loader does once when the network refuses it after
 * its test is over. Answered from the test's application, each such text would be read from Android's resources in
 * the app's language, built anew when Texts keeps another application's (here: each time), and building them asks
 * for the display. Between two tests Robolectric has no configuration, and a display asked for then is set up
 * 0 × 0 and stays so for the whole next test: a dialog on it has no height, and a text field in such a dialog is laid
 * out again and again without end (CoinPickerTest stood still so, about one run in ten of its group). So when a test
 * is over, the texts are no longer its application's (TestCoinfolioApplication). The tests run in the order of their
 * names, in one sandbox.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ThreadLeftoversTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    /** The display's size, as a window opened now would find it. */
    private fun screen(): Rect {
        @Suppress("DEPRECATION") // the default display is the one a new window's size comes from
        val display = app.getSystemService(WindowManager::class.java).defaultDisplay
        @Suppress("DEPRECATION")
        return Rect().also(display::getRectSize)
    }

    @Test fun a_aTestEndsWithAThreadStillAskingForTexts() {
        assertEquals("While a test runs, the texts are its application's", Texts.get(app, TEXT), UserTexts.get(TEXT))
        over = false
        val until = System.nanoTime() + LONGEST_NANOS
        left = thread(isDaemon = true) {
            while (!over && System.nanoTime() < until) {
                // Texts keeps the resources it built last: forgotten, as when another application's were built since.
                runCatching { KEPT.set(Texts, null) }
                runCatching { asked = UserTexts.get(TEXT) }
            }
        }
    }

    @Test fun b_theNextTestStillHasItsScreen() {
        // The thread asked all through the first test's end and this test's set-up.
        val before = asked
        over = true
        left?.join(JOIN_MS)
        val metrics = app.resources.displayMetrics
        assertTrue("The test has a screen at all", metrics.widthPixels > 0 && metrics.heightPixels > 0)
        assertEquals(Rect(0, 0, metrics.widthPixels, metrics.heightPixels), screen())
        if (left != null) assertTrue("The thread did ask, and was answered: $before", before != null)
    }

    @Test fun c_whenATestIsOverTheTextsAreNoLongerItsApplications() {
        assertEquals(Texts.get(app, TEXT), UserTexts.get(TEXT))
        (app as TestCoinfolioApplication).afterTest(javaClass.getMethod("b_theNextTestStillHasItsScreen"))
        assertEquals("A text's number, and nothing asked of Android", "#$TEXT", UserTexts.get(TEXT))
    }

    private companion object {
        val TEXT = R.string.coingecko_rate_limited
        const val LONGEST_NANOS = 20_000_000_000L
        const val JOIN_MS = 5_000L
        val KEPT = Texts::class.java.getDeclaredField("held").apply { isAccessible = true }

        @Volatile var over = false

        @Volatile var asked: String? = null
        var left: Thread? = null
    }
}
