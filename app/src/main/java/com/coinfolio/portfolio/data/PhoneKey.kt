package com.coinfolio.portfolio.data

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/** Where a key of the phone is kept: apart from Android itself, in the phone's protected hardware, or by Android. */
enum class KeyPlace { HARDWARE, ANDROID, UNKNOWN }

/** A key the app encrypts with, and where it comes from. */
interface KeySource {
    /** The key, if it was made and is still there. */
    fun existing(): SecretKey?

    fun make(): SecretKey

    /** Destroys the key: whatever was encrypted with it, wherever a copy of it may be, is read by nobody any more. */
    fun forget()
}

/** The AES-256 key [alias] of the phone's key store, which it never leaves: the store encrypts with it itself. */
class PhoneKey(private val alias: String) : KeySource {
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    override fun existing(): SecretKey? = store().getKey(alias, null) as? SecretKey

    override fun make(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_BITS).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec) }.generateKey()
    }

    override fun forget() = store().deleteEntry(alias)

    /** Where the phone keeps [key], as it says itself. */
    fun place(): KeyPlace = runCatching {
        val key = existing() ?: return KeyPlace.UNKNOWN
        val info = SecretKeyFactory.getInstance(key.algorithm, STORE).getKeySpec(key, KeyInfo::class.java) as KeyInfo
        if (inHardware(info)) KeyPlace.HARDWARE else KeyPlace.ANDROID
    }.getOrDefault(KeyPlace.UNKNOWN)

    private fun inHardware(info: KeyInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return info.securityLevel in HARDWARE
        @Suppress("DEPRECATION")
        return info.isInsideSecureHardware
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val KEY_BITS = 256
        val HARDWARE = setOf(
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT,
            KeyProperties.SECURITY_LEVEL_STRONGBOX,
            KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE,
        )
    }
}
