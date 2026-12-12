package com.coinfolio.portfolio

import android.os.Looper
import android.view.Choreographer
import android.view.View
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.SaidCrashReports
import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import kotlin.coroutines.ContinuationInterceptor
import org.robolectric.Shadows.shadowOf
import org.robolectric.TestLifecycleApplication
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The app as every unit test runs it: Robolectric takes, in place of the app's class, the class of the same package
 * named Test and the app's class name. After each test (its @After included), before Robolectric empties the main
 * thread's queue for the next test:
 * - the windows the test left open are closed, so the Compose views in them let go of what Compose keeps for the
 *   whole sandbox: left open, each would go on being told of every later change;
 * - what is queued on the main thread is run. Compose posts its main dispatcher's turn there (to apply changed state,
 *   to go on recomposing); lost, that dispatcher would wait for it forever and Compose would stop working for every
 *   later test in the sandbox (see ComposeLeftoversTest);
 * - the frame clocks that outlive the test forget their last frame. Compose's main dispatcher and the animators keep
 *   the Choreographer of the sandbox's first test, while Robolectric turns the clock back for each test: a
 *   Choreographer whose last frame is still ahead takes every new frame as going back in time and asks for the next
 *   one, a millisecond on, until the clock has caught up — thousands of empty frames, more with every test.
 */
class TestCoinfolioApplication : CoinfolioApplication(), TestLifecycleApplication {
    /**
     * Crashlytics is not told the settings' choice: a stand-in is, which the tests read (CrashReportsTest). The daily
     * rates of the display currency are not asked of Frankfurter: there are none unless a test puts its own.
     */
    override fun onCreate() {
        container.replaceCrashReports(SaidCrashReports())
        val offline = FxHistory.Source { _, _, _ -> throw IOException("no network in unit tests") }
        container.replaceFxHistory(FxHistory(File(cacheDir, "fx-rates"), offline))
        super.onCreate()
    }

    override fun beforeTest(method: Method) = Unit

    override fun prepareTest(test: Any) = Unit

    override fun afterTest(method: Method) {
        closeWindows()
        shadowOf(Looper.getMainLooper()).idle()
        lastingChoreographers().forEach { ReflectionHelpers.setField(it, "mLastFrameTimeNanos", 0L) }
    }

    /** Every window still open, the last opened first, as the system would close them all. */
    private fun closeWindows() {
        val windows = ReflectionHelpers.callStaticMethod<Any>(Class.forName(WINDOWS), "getInstance")
        ReflectionHelpers.getField<List<View>>(windows, "mViews").toList().asReversed().forEach {
            ReflectionHelpers.callInstanceMethod<Unit>(
                windows,
                "removeView",
                ClassParameter.from(View::class.java, it),
                ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
        }
    }

    /** The Choreographers kept from test to test: Compose's main dispatcher's and the animators' (once made). */
    private fun lastingChoreographers(): List<Choreographer> {
        val compose = (AndroidUiDispatcher.Main[ContinuationInterceptor] as AndroidUiDispatcher).choreographer
        val animators = ReflectionHelpers.getStaticField<ThreadLocal<*>>(Class.forName(ANIMATORS), "sAnimatorHandler")
            .get()
            ?.let { ReflectionHelpers.getField<Any?>(it, "mProvider") }
            ?.takeIf { it.javaClass.name == "$ANIMATORS\$MyFrameCallbackProvider" }
            ?.let { ReflectionHelpers.getField<Choreographer>(it, "mChoreographer") }
        return listOfNotNull(compose, animators).distinct()
    }

    private companion object {
        const val WINDOWS = "android.view.WindowManagerGlobal"
        const val ANIMATORS = "android.animation.AnimationHandler"
    }
}
