package com.coinfolio.portfolio.data.wallets

import java.security.MessageDigest
import java.util.Locale

/**
 * A mark of a public address or of a transaction: sixteen bytes of its hash. Two marks are the same when the
 * addresses are, however each is written (an exchange writes them its own way). A file that keeps marks shows no
 * address: to find it, one would have to try the addresses of the whole network against it.
 */
object PublicMark {
    private const val BYTES = 16
    private const val HEX_DIGITS = 64
    private const val EVM_DIGITS = 40
    private val HEX = Regex("0[xX]\\p{XDigit}{1,64}")

    /** The mark of the address [written]; null for a blank text. */
    fun ofAddress(written: String): String? = written.trim().takeIf { it.isNotEmpty() }?.let { hash(address(it)) }

    /** The mark of the transaction [written]; null for a blank text. */
    fun ofTransaction(written: String): String? =
        written.trim().lowercase(Locale.ROOT).removePrefix("0x").takeIf { it.isNotEmpty() }?.let(::hash)

    /** [text] the one way it is written here: an address of Sui, Aptos or Starknet with the zeros often left out. */
    private fun address(text: String): String {
        val digits = if (HEX.matches(text)) text.drop(2).lowercase(Locale.ROOT) else null
        val checked = if (digits == null) WalletAddresses.check(text) as? AddressCheck.Valid else null
        return when {
            digits != null -> if (digits.length == EVM_DIGITS) digits else digits.padStart(HEX_DIGITS, '0')
            else -> checked?.text ?: text
        }
    }

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).take(BYTES).joinToString("") { "%02x".format(it) }
}
