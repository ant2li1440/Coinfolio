package com.coinfolio.portfolio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coinfolio.portfolio.data.SymbolCoin
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The unit tests ask CoinGecko for no logo: where a logo is, a loader asks the app (AppContainer.logoWeb), and the
 * unit tests' app answers as a phone without the network would. A test that needs answers puts its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OfflineLogosTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test fun theUnitTestsAppDoesNotAnswerWhereALogoIs() {
        val web = AppContainer.of(app).logoWeb
        assertNotSame(LiveLogoWeb, web)
        assertThrows(IOException::class.java) { web.coins(listOf("bitcoin")) }
        assertThrows(IOException::class.java) { web.tickers(listOf("NEWT")) }
        assertThrows(IOException::class.java) { web.coin("bitcoin") }
        assertThrows(IOException::class.java) { web.anew("bitcoin") }
    }

    /** A loader made for a screen asks what the app gives it: here a stand-in that keeps what it was asked. */
    @Test fun aLoaderAsksTheAppsWeb() {
        val asked = CountDownLatch(1)
        val seen = AtomicReference<List<String>>(emptyList())
        AppContainer.of(app).replaceLogoWeb(
            object : LogoWeb {
                override fun coins(ids: Collection<String>): Map<String, String> {
                    seen.set(ids.toList())
                    asked.countDown()
                    return emptyMap()
                }

                override fun tickers(tickers: Collection<String>): List<SymbolCoin> = emptyList()

                override fun coin(id: String): String? = null
            },
        )
        val logos = CoinLogoLoader(app)
        try {
            logos.load(COIN) { }
            assertTrue("The app's web was asked", asked.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf(COIN), seen.get())
        } finally {
            logos.close()
        }
    }

    /**
     * The address a coin had leads to no picture (here: there is no such picture, and a test without the network
     * gets none either): the loader asks the app's web for the coin's address anew, once.
     */
    @Test fun whenAnAddressLedToNoPictureTheAppsWebIsAskedAnew() {
        val over = CountDownLatch(1)
        val asked = CopyOnWriteArrayList<String>()
        AppContainer.of(app).replaceLogoWeb(
            object : LogoWeb {
                override fun coins(ids: Collection<String>): Map<String, String> = ids.associateWith { NO_PICTURE }

                override fun tickers(tickers: Collection<String>): List<SymbolCoin> = emptyList()

                override fun coin(id: String): String? {
                    asked += "coin $id"
                    return null
                }

                override fun anew(id: String): String? {
                    asked += "anew $id"
                    over.countDown()
                    return null
                }
            },
        )
        val logos = CoinLogoLoader(app)
        try {
            logos.load(OTHER_COIN) { }
            assertTrue("The app's web was asked anew", over.await(FETCH_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf("anew $OTHER_COIN"), asked.toList())
        } finally {
            logos.close()
        }
    }

    private companion object {
        /** A coin no other test seeds an address for. */
        const val COIN = "a-coin-of-this-test-only"
        const val OTHER_COIN = "another-coin-of-this-test-only"
        const val NO_PICTURE = "https://assets.coingecko.com/coins/images/0/no-such-picture-of-a-test.png"
        const val WAIT_SECONDS = 10L

        /** A request for a picture gives up after 20 seconds at most. */
        const val FETCH_SECONDS = 40L
    }
}
