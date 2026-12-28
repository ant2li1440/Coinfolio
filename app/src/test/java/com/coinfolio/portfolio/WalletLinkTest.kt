package com.coinfolio.portfolio

import android.content.Intent
import android.net.Uri
import android.os.Looper
import com.coinfolio.portfolio.data.wallets.connect.WalletApp
import com.coinfolio.portfolio.data.wallets.connect.WalletSide
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * A wallet's app leads back to a phone that closed this app meanwhile: the real MainActivity is started by the link,
 * and the account comes in later, as Firebase tells it. The connection is the account's: it goes with it.
 *
 * Firebase is the test's: who is signed in is what the test says, and the cloud store stays off the network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WalletLinkTest {
    private val auth = mock(FirebaseAuth::class.java)
    private var signed: FirebaseUser? = mock(FirebaseUser::class.java).also { `when`(it.uid).thenReturn("a") }
    private lateinit var auths: MockedStatic<FirebaseAuth>
    private lateinit var stores: MockedStatic<FirebaseFirestore>
    private var controller: ActivityController<MainActivity>? = null
    private val activity get() = controller!!.get()
    private val connector get() = AppContainer.of(activity).walletConnector
    private val addresses get() = AppContainer.of(activity).walletRepository.state.value.addresses

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        `when`(auth.currentUser).thenAnswer { signed }
        auths = mockStatic(FirebaseAuth::class.java)
        auths.`when`<FirebaseAuth> { FirebaseAuth.getInstance() }.thenReturn(auth)
        val store = mock(FirebaseFirestore::class.java, RETURNS_DEEP_STUBS)
        stores = mockStatic(FirebaseFirestore::class.java)
        stores.`when`<FirebaseFirestore> { FirebaseFirestore.getInstance() }.thenReturn(store)
    }

    @After fun stop() {
        close()
        stores.close()
        auths.close()
    }

    private fun close() {
        controller?.pause()?.stop()?.destroy()
        controller = null
    }

    /** The app started by [intent], before anyone is known to be signed in. */
    private fun open(intent: Intent) {
        controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        // The nodes never answer: only the addresses matter here.
        val nodes = StandardTestDispatcher()
        AppContainer.of(activity).replaceWalletNetwork({ error("not read") }, { error("not asked") }, nodes)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Firebase tells who is signed in now. */
    private fun told() {
        activity.authListener.onAuthStateChanged(auth)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(signed?.uid, activity.account.activeUid)
    }

    /** Phantom is asked, and what it answers with. */
    private fun answered(): Intent {
        val asked = connector.begin(WalletApp.PHANTOM, null)
        val link = Uri.parse("coinfolio://wallet/phantom").buildUpon()
        WalletSide.phantom(asked, SOLANA).forEach { (name, value) -> link.appendQueryParameter(name, value) }
        return Intent(Intent.ACTION_VIEW, link.build())
    }

    @Test fun aLinkThatStartsTheAppIsTakenOnceTheAccountIsIn() {
        open(Intent(Intent.ACTION_MAIN))
        told()
        val link = answered()
        close()

        open(link)
        assertTrue("Nobody is known to be signed in yet", addresses.isEmpty())
        assertNotNull(connector.pending)
        told()
        assertEquals(SOLANA, addresses.single().address)
        assertEquals("wallet/1", activity.nav.selectedSection)
        assertNull(connector.pending)
    }

    @Test fun signingOutEndsTheConnectionUnderWay() {
        open(Intent(Intent.ACTION_MAIN))
        told()
        val link = answered()
        signed = null
        told()
        assertNull("It was asked for by the account that is gone", connector.pending)

        controller!!.pause().newIntent(link).resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(addresses.isEmpty())
    }

    private companion object {
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    }
}
