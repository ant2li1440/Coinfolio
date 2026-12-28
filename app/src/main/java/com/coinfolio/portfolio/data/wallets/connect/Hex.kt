package com.coinfolio.portfolio.data.wallets.connect

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val KEY_BYTES = 32
private const val HEX = 16
private const val HMAC = "HmacSHA256"

/** [bytes] as small hexadecimal letters. */
internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

/** The key of 32 bytes written as hexadecimal letters in [text]; null when it is none. */
internal fun unhex(text: String): ByteArray? = text.takeIf { it.length == KEY_BYTES * 2 }
    ?.takeIf { it.all { char -> char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F' } }
    ?.chunked(2)?.map { it.toInt(HEX).toByte() }?.toByteArray()

/** 32 bytes made of [key] and [message] that tell nothing of either (HMAC-SHA256). */
internal fun hmac(key: ByteArray, message: ByteArray): ByteArray =
    Mac.getInstance(HMAC).apply { init(SecretKeySpec(key, HMAC)) }.doFinal(message)
