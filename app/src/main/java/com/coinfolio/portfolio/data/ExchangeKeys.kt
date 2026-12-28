package com.coinfolio.portfolio.data

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Base64
import androidx.annotation.VisibleForTesting
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.UserTexts
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONException
import org.json.JSONObject

/** API keys encrypted with an AES-GCM key that never leaves the Android Keystore. */
object ExchangeKeys {
    private const val PREFS = "coinfolio_exchange_keys_v1"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val IV = 12
    private const val TAG_BITS = 128
    private const val TRIES = 2

    private val phone = PhoneKey("coinfolio_exchange_keys")

    /** The key they are encrypted with; tests, which have no key store of a phone, put one of their own here. */
    @VisibleForTesting
    internal var source: KeySource = phone

    /** Where the phone keeps the key they are encrypted with. */
    fun place(): KeyPlace = phone.place()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic fun save(c: Context, exchange: String, credentials: Exchanges.Credentials) {
        val plain = JSONObject().put("key", credentials.key.trim()).put("secret", credentials.secret.trim())
            .put("passphrase", credentials.passphrase).toString().toByteArray(StandardCharsets.UTF_8)
        val sealed = asked {
            val key = source.existing() ?: source.make()
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key) }
            cipher.iv + cipher.doFinal(plain)
        }
        prefs(c).edit().putString(exchange, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    /**
     * The key of [exchange]; null when none is kept. One that can never be decrypted again (the phone's own key is
     * gone, as after a restore, or it is damaged) is useless and forgotten. While the phone's key store only fails now,
     * it is kept, and an ExchangeException says to try again.
     */
    @JvmStatic fun load(c: Context, exchange: String): Exchanges.Credentials? {
        val raw = prefs(c).getString(exchange, null) ?: return null
        val kept = asked { source.existing()?.let { open(raw, it) } }
        if (kept == null) delete(c, exchange)
        return kept
    }

    /** What [work] gets of the phone's key store, asked twice: some fail for a moment while they are busy. */
    private fun <T> asked(work: () -> T): T {
        repeat(TRIES) {
            try {
                return work()
            } catch (ignored: GeneralSecurityException) {
                // Asked again.
            } catch (ignored: ProviderException) {
                // Asked again.
            }
        }
        throw Exchanges.ExchangeException(UserTexts.get(R.string.exchange_key_store_busy))
    }

    /** What [raw] keeps, opened with [key]; null when this key opens it no more. */
    private fun open(raw: String, key: SecretKey): Exchanges.Credentials? = try {
        val sealed = Base64.decode(raw, Base64.NO_WRAP)
        require(sealed.size > IV)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV))
        val json = JSONObject(String(cipher.doFinal(sealed, IV, sealed.size - IV), StandardCharsets.UTF_8))
        Exchanges.Credentials(json.getString("key"), json.getString("secret"), json.optString("passphrase"))
    } catch (ignored: AEADBadTagException) {
        null
    } catch (ignored: KeyPermanentlyInvalidatedException) {
        null
    } catch (ignored: IllegalArgumentException) {
        null
    } catch (ignored: JSONException) {
        null
    }

    @JvmStatic fun has(c: Context, exchange: String) = prefs(c).contains(exchange)

    /** Forgets the key of [exchange], and with the last one the phone's key they were encrypted with. */
    @JvmStatic fun delete(c: Context, exchange: String) {
        prefs(c).edit().remove(exchange).apply()
        if (prefs(c).all.isEmpty()) runCatching { source.forget() }
    }
}
