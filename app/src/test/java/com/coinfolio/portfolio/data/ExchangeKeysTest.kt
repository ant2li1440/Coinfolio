package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.AppLanguage
import java.security.KeyStoreException
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The exchanges' keys kept on the phone; the key they are encrypted with is of the kind the phone's store makes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExchangeKeysTest {
    /** A key store that fails [failing] times before it answers. */
    private class Store : KeySource {
        var key: SecretKey? = null
        var failing: MutableList<Exception> = mutableListOf()

        override fun existing(): SecretKey? {
            failing.removeFirstOrNull()?.let { throw it }
            return key
        }

        override fun make(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }

        override fun forget() {
            key = null
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val store = Store()
    private val real = ExchangeKeys.source
    private val prefs = app.getSharedPreferences("coinfolio_exchange_keys_v1", 0)

    @Before fun start() {
        AppLanguage.use(false)
        ExchangeKeys.source = store
    }

    @After fun restore() {
        ExchangeKeys.source = real
    }

    private fun save(exchange: String) =
        ExchangeKeys.save(app, exchange, Exchanges.Credentials(" the-key ", "the-secret", "the-words"))

    @Test fun aKeyIsKeptUnreadableAndComesBack() {
        save("okx")
        val kept = prefs.getString("okx", null).orEmpty()
        assertFalse(kept, "the-" in kept)
        val read = ExchangeKeys.load(app, "okx")!!
        assertEquals(listOf("the-key", "the-secret", "the-words"), listOf(read.key, read.secret, read.passphrase))
        assertNull(ExchangeKeys.load(app, "binance"))
    }

    /** With the last exchange goes the phone's key: a copy of the app's files made before opens with nothing. */
    @Test fun thePhonesKeyIsDestroyedWithTheLastExchanges() {
        save("okx")
        save("kraken")
        val copy = prefs.getString("okx", null)
        ExchangeKeys.delete(app, "okx")
        assertEquals("the-key", ExchangeKeys.load(app, "kraken")?.key)
        ExchangeKeys.delete(app, "kraken")
        assertNull(store.key)
        save("binance")
        prefs.edit().putString("okx", copy).apply()
        assertNull("The old copy opens with no new key", ExchangeKeys.load(app, "okx"))
        assertEquals("the-key", ExchangeKeys.load(app, "binance")?.key)
    }

    @Test fun aKeyStoreThatIsBusyLosesNothing() {
        save("okx")
        store.failing += KeyStoreException("busy")
        assertEquals("Asked again at once", "the-key", ExchangeKeys.load(app, "okx")?.key)
        store.failing += listOf(ProviderException("busy"), KeyStoreException("busy"))
        val said = assertThrows(Exchanges.ExchangeException::class.java) { ExchangeKeys.load(app, "okx") }
        assertEquals("Телефон сейчас не отдал сохранённый ключ биржи. Попробуйте ещё раз через минуту.", said.message)
        assertTrue(ExchangeKeys.has(app, "okx"))
        assertEquals("the-key", ExchangeKeys.load(app, "okx")?.key)
    }

    @Test fun aKeyNothingCanOpenAnyMoreIsForgotten() {
        for (spoilt in listOf<() -> Unit>(
            { store.make() },
            { store.key = null },
            { prefs.edit().putString("okx", "AAAA").apply() },
            { prefs.edit().putString("okx", "not Base64!").apply() },
        )) {
            save("okx")
            spoilt()
            assertNull(ExchangeKeys.load(app, "okx"))
            assertFalse(ExchangeKeys.has(app, "okx"))
        }
    }
}
