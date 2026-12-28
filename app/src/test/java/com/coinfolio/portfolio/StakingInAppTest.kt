package com.coinfolio.portfolio

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.PaidReward
import com.coinfolio.portfolio.data.PaidRewards
import com.coinfolio.portfolio.data.RewardBook
import com.coinfolio.portfolio.data.RewardSource
import com.google.firebase.FirebaseApp
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * «Стейкинг» in the real MainActivity with the fixture's portfolio: its row on the home page is there only while the
 * open portfolio has coins that earn, it opens the page, and Back goes from an exchange opened there to the page and
 * then home. What earns is in the portfolio's value once, as the exchange's other coins.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class StakingInAppTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    @After fun stop() {
        controller.get().dialogs().dismissAll()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        StakingFixture.forget(app)
        AppContainer.of(app).ownStakes.forgetAll()
    }

    private fun draw() {
        fixture.invoke("render")
        idle()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        compose.waitForIdleIfShown()
    }

    private fun back() {
        controller.get().onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun texts() = UiNodes.texts(controller.get().window.decorView).map { it.value.replace('\u00A0', ' ') }

    /** What the open portfolio's exchanges add to its value. */
    private fun held() = HomeGraph(controller.get()).assets().heldValue

    @Test fun theRowIsThereWhileSomethingEarnsAndOpensThePage() {
        draw()
        assertFalse("Binance is counted elsewhere, and nothing earns there", TITLE in texts())

        StakingFixture.connect(app, StakingFixture.binance())
        StakingFixture.connect(app, StakingFixture.okx())
        // 5 500.40 on Binance and 780 on OKX, all of it earning, and 850 of ether that does not.
        assertEquals(7130.4, held(), 1e-6)
        draw()
        compose.onNodeWithContentDescription("$TITLE: ", substring = true).performScrollTo().performClick()
        idle()
        assertTrue(texts().toString(), "5 позиций. Эти монеты уже входят в стоимость портфеля." in texts())
        assertEquals("staking", controller.get().nav.route())
        assertEquals("staking", controller.get().nav.screenName())

        compose.onNodeWithText("OKX").performScrollTo().performClick()
        idle()
        assertEquals("exchange/okx", controller.get().nav.route())
        back()
        assertEquals("staking", controller.get().nav.route())
        back()
        assertTrue(controller.get().nav.home())
    }

    /** «История наград» asks the exchanges when it opens, is drawn again when they answer, and Back leaves it. */
    @Test fun theRewardsAreAPageOverStaking() {
        val told = PaidRewards(listOf(PaidReward(System.currentTimeMillis() - 1, "USDT", 0.5)))
        AppContainer.of(app).replaceRewards(
            RewardBook({ listOf(RewardSource("flexible") { _, _ -> told }) }, Dispatchers.Unconfined),
        )
        StakingFixture.connect(app, StakingFixture.binance())
        draw()
        compose.onNodeWithContentDescription("$TITLE: ", substring = true).performScrollTo().performClick()
        idle()
        compose.onNodeWithText("История наград").performScrollTo().performClick()
        idle()
        assertEquals("rewards", controller.get().nav.route())
        assertTrue(texts().toString(), "0,5 USDT" in texts())
        back()
        assertEquals("staking", controller.get().nav.route())
    }

    /** SOL staked natively is in no balance of the wallet: with it the portfolio is worth more, and once. */
    @Test fun whatAWalletStakedIsInTheValueOnceAndOnThePage() {
        draw()
        val before = held()
        StakingFixture.wallets(app)
        // 6.5 SOL at 150, 5.75 of them staked, and 1100 TRX at 0.25, 1000 of them staked.
        assertEquals(before + 1250.0, held(), 1e-6)
        draw()
        compose.onNodeWithContentDescription("$TITLE: ", substring = true).performScrollTo().performClick()
        idle()
        compose.onNodeWithText("Phantom").performScrollTo().performClick()
        idle()
        assertEquals("wallet/1", controller.get().nav.route())
        assertTrue(texts().toString(), "Solana · в стейкинге 5,75" in texts())
        back()
        assertEquals("staking", controller.get().nav.route())
    }

    /** A coin's «Операция» → «Отметить стейкинг»: the mark is on the page and on the home page, the value stays. */
    @Test fun aCoinIsMarkedFromItsPage() {
        draw()
        val before = value()
        controller.get().pages.coinPage().showOperationMenu("ethereum")
        idle()
        val menu = ShadowDialog.getLatestDialog()
        assertTrue(UiDialogs.choose(menu, UiDialogs.items(menu).indexOf("Отметить стейкинг")))
        idle()
        val form = ShadowDialog.getLatestDialog()
        UiDates.fields(form.window!!.decorView).first().type("0.5")
        assertTrue(UiDialogs.positive(form).press())
        idle()
        assertEquals(listOf("ethereum" to 0.5), AppContainer.of(app).ownStakes.of(null).map { it.coin to it.amount })
        draw()
        assertEquals("A mark adds nothing", before, value(), 1e-9)
        compose.onNodeWithContentDescription("$TITLE: ", substring = true).performScrollTo().performClick()
        idle()
        assertTrue(texts().toString(), "Отмечено вами" in texts())
    }

    private fun value() = HomeGraph(controller.get()).assets().value!!

    private companion object {
        const val TITLE = "Стейкинг"
        const val DRAIN_MS = 500L
    }
}
