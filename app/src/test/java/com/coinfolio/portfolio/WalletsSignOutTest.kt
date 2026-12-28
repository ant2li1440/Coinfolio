package com.coinfolio.portfolio

import android.os.Looper
import androidx.work.WorkManager
import com.coinfolio.portfolio.data.OwnStake
import com.coinfolio.portfolio.data.OwnStakeBook
import com.coinfolio.portfolio.data.OwnTerms
import com.coinfolio.portfolio.data.PreferenceText
import com.coinfolio.portfolio.data.wallets.ConnectedWallet
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.coinfolio.portfolio.data.wallets.WalletChoice
import com.coinfolio.portfolio.data.wallets.WalletPrices
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The addresses followed on this phone belong to the account signed in: signing out forgets them and their coins'
 * prices, as exchange keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletsSignOutTest {
    private lateinit var controller: ActivityController<MainActivity>

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
    }

    @Test fun signingOutForgetsTheFollowedAddressesAndTheirPrices() {
        val activity = controller.get()
        val wallets = AppContainer.of(activity).wallets
        wallets.follow("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", "Cold", WalletChoice.New(Wallet.LEDGER))
        prices().write(WalletPrices.encode(WalletPrices(1L, mapOf("bitcoin" to 1.0))))
        assertEquals(listOf("Cold"), keptOnThePhone().map { it.name })
        assertEquals(mapOf("bitcoin" to 1.0), WalletPrices.decode(prices().read())?.usd)
        activity.account.activeUid = "wallet-user"
        val container = AppContainer.of(activity)
        container.replaceWalletNetwork({ error("not read") }, { error("not priced") }, Dispatchers.Unconfined)
        runBlocking { container.walletMoves.read(wallets.addresses) }
        assertEquals(1, container.walletMoves.state.value.size)

        activity.switcher.switchAccount(null as FirebaseUser?)

        assertEquals("The transfers", 0, container.walletMoves.state.value.size)
        assertEquals(emptyList<FollowedAddress>(), wallets.addresses)
        assertEquals(emptyList<ConnectedWallet>(), wallets.wallets)
        assertEquals(emptyList<FollowedAddress>(), keptOnThePhone())
        assertNull(WalletPrices.decode(prices().read()))
    }

    @Test fun signingOutForgetsTheCoinsMarkedAsStaked() {
        val activity = controller.get()
        val marks = AppContainer.of(activity).ownStakes
        marks.save(OwnStake("", null, "ethereum", "ETH", 2.0, OwnTerms("Lido")))
        activity.account.activeUid = "wallet-user"

        activity.switcher.switchAccount(null as FirebaseUser?)

        assertEquals(emptyList<OwnStake>(), marks.of(null))
        val kept = OwnStakeBook(PreferenceText(activity, "coinfolio_stakes_v1", "book"))
        assertEquals(emptyList<OwnStake>(), kept.of(null))
    }

    /**
     * The app starts with a wallet connected: it will be read in the background. Then it turns out that nobody is
     * signed in, and it will not.
     */
    @Test fun signingOutStopsTheReadingInTheBackground() {
        AppContainer.of(controller.get()).walletRepository
            .follow("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", "Cold", WalletChoice.New(Wallet.LEDGER))
        assertEquals(0, planned())
        val started = Robolectric.buildActivity(MainActivity::class.java).create()
        assertEquals(1, planned())

        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, planned())
        started.destroy()
    }

    /** How many readings in the background will still run. */
    private fun planned() = WorkManager.getInstance(controller.get()).getWorkInfosForUniqueWork(WalletWork.WORK)
        .get().count { !it.state.isFinished }

    private fun prices() = PreferenceText(controller.get(), "coinfolio_wallets_v1", "prices")

    /** What a new book reads from the text kept on the phone. */
    private fun keptOnThePhone() =
        WalletBook(PreferenceText(controller.get(), "coinfolio_wallets_v1", "book")).addresses
}
