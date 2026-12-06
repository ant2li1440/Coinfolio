package com.coinfolio.portfolio.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** API keys encrypted with an AES-GCM key that never leaves the Android Keystore. */
object ExchangeKeys {
    private const val ALIAS = "coinfolio_exchange_keys"
    private const val PREFS = "coinfolio_exchange_keys_v1"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        generator.init(KeyGenParameterSpec.Builder(ALIAS, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generator.generateKey()
    }

    @JvmStatic fun save(c: Context, exchange: String, credentials: Exchanges.Credentials) {
        val plain = JSONObject().put("key", credentials.key.trim()).put("secret", credentials.secret.trim())
            .put("passphrase", credentials.passphrase).toString().toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain)
        prefs(c).edit().putString(exchange, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    @JvmStatic fun load(c: Context, exchange: String): Exchanges.Credentials? {
        val raw = prefs(c).getString(exchange, null) ?: return null
        return try {
            val sealed = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
            val json = JSONObject(String(cipher.doFinal(sealed, 12, sealed.size - 12), StandardCharsets.UTF_8))
            Exchanges.Credentials(json.getString("key"), json.getString("secret"), json.optString("passphrase"))
        } catch (e: Exception) {
            // A key that can no longer be decrypted (e.g. after a device restore) is useless: forget it.
            delete(c, exchange); null
        }
    }

    @JvmStatic fun has(c: Context, exchange: String) = prefs(c).contains(exchange)

    @JvmStatic fun delete(c: Context, exchange: String) { prefs(c).edit().remove(exchange).apply() }
}
