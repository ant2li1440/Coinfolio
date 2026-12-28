package com.coinfolio.portfolio

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.nft.Nft
import com.coinfolio.portfolio.data.nft.NftCollection
import com.coinfolio.portfolio.data.nft.NftFinds
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.Network
import com.google.firebase.FirebaseApp
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/**
 * «NFT» in the real MainActivity with the fixture's portfolio: the row on the home page opens the list, a long one
 * makes only the rows on screen, and Back from an item leads to where the list was left.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class NftInAppTest {
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var controller: ActivityController<MainActivity>
    private val fixture = ScreensVisualTest()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val nfts by lazy { NftFixture(app) }
    private val nav get() = controller.get().nav
    private val list get() = controller.get().services.frame().rowsList

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        nfts.install()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        fixture.activity = controller.get()
        fixture.seed()
    }

    @After fun stop() {
        controller.get().dialogs().dismissAll()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        nfts.forget()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
        compose.waitForIdleIfShown()
    }

    private fun draw() {
        fixture.invoke("render")
        idle()
    }

    private fun back() {
        controller.get().onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun texts() = UiNodes.texts(controller.get().window.decorView).map { it.value }

    @Test fun backFromAnItemLeadsToWhereTheListWasLeft() {
        val many = (1..COUNT).map { Nft(Network.SOLANA, "id$it", NftCollection("c", "Club"), "Cat #$it") }
        nfts.told = mapOf(AddressKind.SOLANA to NftFinds(many))
        draw()
        assertFalse("No wallet has any", "NFT" in texts())
        nfts.follow()
        draw()
        compose.onNodeWithContentDescription("NFT: ", substring = true).performScrollTo().performClick()
        idle()
        assertEquals("nfts", nav.route())
        assertTrue(texts().toString(), "$COUNT предметов · 1 коллекция" in texts())
        assertFalse("Rows off the screen are not made", "Cat #$COUNT" in texts())

        val rows = assertNotNull("A list of its own", list).let { list!! }
        rows.showAt(MIDDLE, 0)
        idle()
        assertEquals(MIDDLE, rows.firstShown())
        compose.onNodeWithContentDescription("Cat #${2 * MIDDLE + 1}. ", substring = true).performClick()
        idle()
        assertEquals("nft", nav.route())
        assertEquals("nft", nav.screenName())
        assertTrue(texts().toString(), "Cat #${2 * MIDDLE + 1}" in texts())
        back()
        assertEquals("nfts", nav.route())
        assertEquals(MIDDLE, list!!.firstShown())
        draw()
        assertEquals("Drawn again, it stays", MIDDLE, list!!.firstShown())
        back()
        assertTrue(nav.home())

        compose.onNodeWithContentDescription("NFT: ", substring = true).performScrollTo().performClick()
        idle()
        assertEquals("Opened anew, it starts at its top", 0, list!!.firstShown())
    }

    /** Collectibles have no price here: with them the portfolio is worth what it was. */
    @Test fun theValueOfThePortfolioDoesNotKnowOfThem() {
        val before = HomeGraph(controller.get()).assets().heldValue
        nfts.follow()
        controller.get().go.navigate("nfts")
        idle()
        assertEquals(before, HomeGraph(controller.get()).assets().heldValue, 0.0)
    }

    private companion object {
        const val COUNT = 60
        const val MIDDLE = 12
        const val DRAIN_MS = 500L
    }
}
