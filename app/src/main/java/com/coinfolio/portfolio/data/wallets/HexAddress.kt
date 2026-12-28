package com.coinfolio.portfolio.data.wallets

import java.math.BigInteger
import java.util.Locale

/**
 * The addresses of Sui, Aptos and Starknet: «0x» and up to 64 hex digits, with no checksum and nothing that tells one
 * network from another — or from a private key, which is written the same way. So such a text is an address only when
 * its owner says which network it is of; it is then kept with all its 64 digits, whatever zeros were left out.
 */
internal object HexAddress {
    private const val DIGITS = 64
    private const val HEX = 16
    private val WRITTEN = Regex("0[xX]\\p{XDigit}{1,64}")

    /** Longer than an Ethereum-like address: one of these networks', or a private key. */
    private val LONG = Regex("0[xX]\\p{XDigit}{41,64}")

    /** The networks written so. */
    val KINDS = listOf(AddressKind.SUI, AddressKind.APTOS, AddressKind.STARKNET)

    /** What Starknet's addresses are less than: 2^251 + 17 · 2^192 + 1. */
    private val STARKNET_END = BigInteger("800000000000011000000000000000000000000000000000000000000000001", HEX)

    fun looks(text: String): Boolean = LONG.matches(text)

    /** [text] as an address of [kind], one of [KINDS]. */
    fun check(text: String, kind: AddressKind): AddressCheck {
        val digits = text.takeIf { WRITTEN.matches(it) }?.substring(2)?.lowercase(Locale.ROOT)
        val number = digits?.let { BigInteger(it, HEX) }
        val fits = when (kind) {
            AddressKind.SUI -> digits?.length == DIGITS
            AddressKind.STARKNET -> number != null && number.signum() > 0 && number < STARKNET_END
            else -> digits != null
        }
        return if (fits) {
            AddressCheck.Valid(kind, "0x" + digits.orEmpty().padStart(DIGITS, '0'))
        } else {
            AddressCheck.Refused(Refusal.UNKNOWN)
        }
    }

    /**
     * [contract] written the one way it is compared: its address in lower case without the zeros it begins with. What
     * follows the address («::usdc::USDC») is a name, whose letter case tells one from another.
     */
    fun short(contract: String): String {
        val address = contract.substringBefore("::")
        val digits = address.lowercase(Locale.ROOT).removePrefix("0x").trimStart('0')
        return "0x$digits" + contract.removePrefix(address)
    }
}
