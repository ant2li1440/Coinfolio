package com.coinfolio.portfolio

import android.os.Looper
import android.view.Choreographer
import android.view.View
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.coinfolio.portfolio.data.FxHistory
import com.coinfolio.portfolio.data.PriceChain
import com.coinfolio.portfolio.data.SaidCrashReports
import com.coinfolio.portfolio.data.SaidUsageStats
import com.coinfolio.portfolio.data.SymbolCoin
import com.coinfolio.portfolio.data.wallets.AddressReader
import com.coinfolio.portfolio.data.wallets.WalletTransport
import com.coinfolio.portfolio.data.wallets.connect.TonBridge
import com.coinfolio.portfolio.data.wallets.connect.WalletServers
import com.coinfolio.portfolio.domain.UserTexts
import com.coinfolio.portfolio.ui.login.Onboarding
import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.Dispatchers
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
 *   one, a millisecond on, until the clock has caught up — thousands of empty frames, more with every test;
 * - the texts of code without a Context (UserTexts) are no longer this application's. A thread the test left at work
 *   (a logo's loader the network answers late) may ask for one when the test is over: the words of an error nobody
 *   will read. Answered from this application, they would make Android build its resources in the app's language
 *   (Texts), and through them Robolectric's display. Between two tests Robolectric has no configuration: a display
 *   set up then is 0 × 0 for the whole next test, a dialog on it has no height, and a text field in such a dialog is
 *   laid out again and again without end (see ThreadLeftoversTest).
 */
class TestCoinfolioApplication : CoinfolioApplication(), TestLifecycleApplication {
    /**
     * Crashlytics is not told the settings' choice: a stand-in is, which the tests read (CrashReportsTest). The daily
     * rates of the display currency are not asked of Frankfurter: there are none unless a test puts its own. The
     * addresses of the coins' logos are not asked of CoinGecko: it does not answer, unless a test puts its own. The
     * followed addresses are not read from the networks' nodes nor priced: each network fails to answer. The app
     * has no Project ID at WalletConnect, whether the build was given one or not, unless a test puts a relay of its
     * own. The cards before the first sign-in were seen: a signed-out page shows its sign-in card, unless a test
     * clears them (OnboardingTest).
     */
    override fun onCreate() {
        container.replaceCrashReports(SaidCrashReports())
        container.replaceUsageStats(SaidUsageStats())
        val offline = FxHistory.Source { _, _, _ -> throw IOException("no network in unit tests") }
        container.replaceFxHistory(FxHistory(File(cacheDir, "fx-rates"), offline))
        container.replaceLogoWeb(OfflineLogos)
        container.replaceWalletNetwork(
            AddressReader(OfflineNodes, container.tokenCatalogue)::read,
            { PriceChain.Answer(null, "no network in unit tests") },
            Dispatchers.IO,
        )
        container.replaceWalletServers(
            Dispatchers.IO,
            WalletServers(relay = null) { url -> TonBridge(url, OfflineNodes) },
        )
        super.onCreate()
        Onboarding.of(this).finish()
    }

    override fun beforeTest(method: Method) = Unit

    override fun prepareTest(test: Any) = Unit

    override fun afterTest(method: Method) {
        closeWindows()
        shadowOf(Looper.getMainLooper()).idle()
        lastingChoreographers().forEach { ReflectionHelpers.setField(it, "mLastFrameTimeNanos", 0L) }
        UserTexts.use(NoTexts)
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

    /** The texts when no test runs: a text's number, as UserTexts gives without an app; Android is asked nothing. */
    private object NoTexts : UserTexts.Source {
        override fun text(id: Int, args: Array<out Any>): String = "#$id"
    }

    /** CoinGecko as a test without the network finds it when it asks where a logo is: it does not answer. */
    private object OfflineLogos : LogoWeb {
        override fun coins(ids: Collection<String>): Map<String, String> = throw IOException(NO_NETWORK)

        override fun tickers(tickers: Collection<String>): List<SymbolCoin> = throw IOException(NO_NETWORK)

        override fun coin(id: String): String? = throw IOException(NO_NETWORK)
    }

    /** The networks' nodes as a test without the network finds them: none answers. */
    private object OfflineNodes : WalletTransport {
        override fun get(url: String): String = throw IOException("no network in unit tests")

        override fun post(url: String, json: String): String = throw IOException("no network in unit tests")
    }

    private companion object {
        const val NO_NETWORK = "no network in unit tests"
        const val WINDOWS = "android.view.WindowManagerGlobal"
        const val ANIMATORS = "android.animation.AnimationHandler"
    }
}
