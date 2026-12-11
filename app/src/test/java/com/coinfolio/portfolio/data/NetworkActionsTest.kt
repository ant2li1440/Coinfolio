package com.coinfolio.portfolio.data

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.AppLanguage
import com.coinfolio.portfolio.Background
import com.coinfolio.portfolio.domain.Portfolio
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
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
import org.robolectric.annotation.Config

/** Exchange keys, balances and coin search: the messages the screens show, off the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NetworkActionsTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before fun russian() = AppLanguage.use(false)

    @After fun russianAgain() = AppLanguage.use(false)

    private class Gateway(private val failure: Exception?) : ExchangeGateway {
        val calls = mutableListOf<String>()
        override fun connect(context: Context, exchange: String, credentials: Exchanges.Credentials) {
            calls += "connect $exchange ${credentials.key}"
            failure?.let { throw it }
        }
        override fun refresh(context: Context, exchange: String) {
            calls += "refresh $exchange"
            failure?.let { throw it }
        }
    }

    private fun exchanges(failure: Exception?) = ExchangeRepository(context, Gateway(failure), Dispatchers.Unconfined)

    @Test fun exchangeMessagesMatchTheScreen() = runTest {
        val key = Exchanges.Credentials("k", "s")
        assertNull(exchanges(null).connect(Exchanges.BINANCE, key))
        assertNull(exchanges(null).refresh(Exchanges.OKX))
        // The exchange's own explanation is shown as is.
        val refused = Exchanges.ExchangeException("Ключ разрешает торговлю.")
        assertEquals("Ключ разрешает торговлю.", exchanges(refused).connect(Exchanges.BINANCE, key))
        // Anything else gets the general message of each action, in the chosen language.
        val unreadable = exchanges(IOException("x")).connect(Exchanges.OKX, key)
        assertEquals("Не удалось проверить или сохранить ключ.", unreadable)
        assertEquals("Не удалось прочитать ответ биржи.", exchanges(IllegalStateException()).refresh(Exchanges.OKX))
        AppLanguage.use(true)
        assertEquals("Could not read the exchange response.", exchanges(IOException()).refresh(Exchanges.BINANCE))
    }

    @Test fun scopeVariantsAnswerOnTheMainThreadThenEnd() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val gateway = Gateway(null)
        val repository = ExchangeRepository(context, gateway, Dispatchers.Unconfined)
        val messages = mutableListOf<String?>()
        repository.connectIn(activity.lifecycleScope, Exchanges.OKX, Exchanges.Credentials("k", "s", "p"),
            { messages += it }, { messages += "ended" })
        repository.refreshIn(activity.lifecycleScope, Exchanges.OKX, { messages += it }, { messages += "ended" })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("connect ${Exchanges.OKX} k", "refresh ${Exchanges.OKX}"), gateway.calls)
        assertEquals(listOf<String?>(null, "ended", null, "ended"), messages)
    }

    @Test fun searchGivesCoinsOrTheReason() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val btc = Portfolio.Asset("bitcoin", "BTC", "Bitcoin", "◈")
        val search = CoinSearch({ term ->
            if (term.length > 3) throw IOException("Для поиска CoinGecko укажите не более 100 символов.")
            listOf(btc)
        }, Dispatchers.Unconfined)
        val answers = mutableListOf<Pair<List<Portfolio.Asset>?, String?>>()
        search.searchIn(activity.lifecycleScope, "btc") { found, problem -> answers += found to problem }
        search.searchIn(activity.lifecycleScope, "too long") { found, problem -> answers += found to problem }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(listOf(btc) to null, null to "Для поиска CoinGecko укажите не более 100 символов."),
            answers)
    }

    @Test fun backgroundWorkIsDroppedWithTheActivity() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val got = mutableListOf<Int>()
        Background.load(controller.get(), { 7 }) { got += it }
        shadowOf(Looper.getMainLooper()).idle()
        // Dispatchers.IO is a real thread: wait for the answer to be posted back.
        val deadline = System.currentTimeMillis() + 5000
        while (got.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(listOf(7), got)
        controller.pause().stop().destroy()
        Background.load(controller.get(), { 8 }) { got += it }
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(7), got)
    }
}
