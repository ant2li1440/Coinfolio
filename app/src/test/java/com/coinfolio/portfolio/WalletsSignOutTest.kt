package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.PreferenceText
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.WalletBook
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The addresses followed on this phone belong to the account signed in: signing out forgets them, as exchange keys. */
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

    @Test fun signingOutForgetsTheFollowedAddresses() {
        val activity = controller.get()
        val wallets = AppContainer.of(activity).wallets
        wallets.follow("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", "Cold")
        assertEquals(listOf("Cold"), keptOnThePhone().map { it.name })
        activity.account.activeUid = "wallet-user"

        activity.switcher.switchAccount(null as FirebaseUser?)

        assertEquals(emptyList<FollowedAddress>(), wallets.addresses())
        assertEquals(emptyList<FollowedAddress>(), keptOnThePhone())
    }

    /** What a new book reads from the text kept on the phone. */
    private fun keptOnThePhone() =
        WalletBook(PreferenceText(controller.get(), "coinfolio_wallets_v1", "book")).addresses()
}
