package com.coinfolio.portfolio.data.wallets

import java.util.Locale

/** The networks an address can belong to: Bitcoin, the networks that share Ethereum's addresses, and Solana. */
enum class AddressKind { BITCOIN, EVM, SOLANA }

/** Why a typed text is not taken as an address to follow. */
enum class Refusal {
    /** Nothing was typed. */
    EMPTY,

    /** Recovery words: whoever has them owns the wallet. */
    SECRET_WORDS,

    /** A private key (Bitcoin's WIF or xprv, 64 hex digits, Solana's secret key): whoever has it owns the wallet. */
    PRIVATE_KEY,

    /** A Bitcoin extended public key (xpub, ypub, zpub): every address of a wallet; not followed yet. */
    EXTENDED_KEY,

    /** An address of a test network, whose coins are worth nothing. */
    TEST_NETWORK,

    /** An address with a mistyped character: its checksum does not match. */
    CHECKSUM,

    /** Not an address of a network the app follows. */
    UNKNOWN,
}

/** What a text typed as an address turned out to be. */
sealed interface AddressCheck {
    /**
     * An address of [kind], written as [text] is kept and shown: an Ethereum-like one with the letter case of its
     * checksum (EIP-55), a segwit one in lower case, others as typed.
     */
    data class Valid(val kind: AddressKind, val text: String) : AddressCheck

    /** Not an address to follow, for [refusal]. */
    data class Refused(val refusal: Refusal) : AddressCheck
}

/**
 * Tells what a text typed or pasted as a public address is. Only public addresses are followed: the app never asks
 * for anything that could move coins, and recovery words or a private key pasted by mistake are refused, so that
 * they are never kept and never sent anywhere.
 */
object WalletAddresses {
    private const val MIN_SECRET_WORDS = 12
    private const val SOLANA_KEY = 32
    private const val SOLANA_SECRET = 64
    private const val LEGACY = 25
    private const val P2PKH = 0x00
    private const val P2SH = 0x05
    private const val TEST_P2PKH = 0x6f
    private const val TEST_P2SH = 0xc4
    private const val BYTE = 0xff
    private const val NIBBLE_BITS = 4
    private const val NIBBLE = 0xf
    private const val UPPER_FROM = 8
    private const val WIF_UNCOMPRESSED = 37
    private const val WIF_COMPRESSED = 38
    private const val WIF_MAIN = 0x80
    private const val WIF_TEST = 0xef
    private val SPACES = Regex("[\\s\u3000]+")
    private val WORD = Regex("\\p{L}+")
    private val HEX_KEY = Regex("(0[xX])?\\p{XDigit}{64}")
    private val KEY_PAIR = Regex("\\[\\s*\\d{1,3}(\\s*,\\s*\\d{1,3}){63}\\s*]")
    private val EVM = Regex("0[xX]\\p{XDigit}{40}")
    private val SEGWIT = Regex("(bc|tb|bcrt)1.*", RegexOption.IGNORE_CASE)
    private val EXTENDED = Regex("[xyzYZtuv](pub|prv)[1-9A-HJ-NP-Za-km-z]{107}")

    /** What [typed] is, the spaces around it dropped. */
    fun check(typed: String): AddressCheck {
        val text = typed.trim()
        return when {
            text.isEmpty() -> AddressCheck.Refused(Refusal.EMPTY)
            secretWords(text) -> AddressCheck.Refused(Refusal.SECRET_WORDS)
            HEX_KEY.matches(text) || KEY_PAIR.matches(text) -> AddressCheck.Refused(Refusal.PRIVATE_KEY)
            EVM.matches(text) -> evm(text.substring(2))
            SEGWIT.matches(text) -> segwit(text)
            EXTENDED.matches(text) ->
                AddressCheck.Refused(if (text.startsWith("prv", 1)) Refusal.PRIVATE_KEY else Refusal.EXTENDED_KEY)
            else -> base58(text)
        }
    }

    /**
     * The 40 hex digits [lower] (in lower case) with the letter case of their checksum (EIP-55): a letter is upper
     * case where the same place of the Keccak-256 hash of the lower-case digits holds 8 or more.
     */
    fun checksummed(lower: String): String {
        val hash = Keccak.hash(lower.toByteArray(Charsets.US_ASCII))
        return lower.mapIndexed { index, char ->
            val byte = hash[index / 2].toInt() and BYTE
            val nibble = if (index % 2 == 0) byte shr NIBBLE_BITS else byte and NIBBLE
            if (char.isLetter() && nibble >= UPPER_FROM) char.uppercaseChar() else char
        }.joinToString("")
    }

    /** Twelve words or more of letters only, numbered or not: recovery words, in any language. */
    private fun secretWords(text: String): Boolean =
        text.split(SPACES).count { WORD.matches(it) } >= MIN_SECRET_WORDS

    /** An Ethereum-like address from its 40 [hex] digits: all in one case, or with the case its checksum gives. */
    private fun evm(hex: String): AddressCheck {
        val lower = hex.lowercase(Locale.ROOT)
        val written = checksummed(lower)
        val oneCase = hex == lower || hex == hex.uppercase(Locale.ROOT)
        return if (oneCase || hex == written) {
            AddressCheck.Valid(AddressKind.EVM, "0x$written")
        } else {
            AddressCheck.Refused(Refusal.CHECKSUM)
        }
    }

    /** A segwit address: on Bitcoin's main network («bc1…») when its checksum matches. */
    private fun segwit(text: String): AddressCheck {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            !lower.startsWith("bc1") -> AddressCheck.Refused(Refusal.TEST_NETWORK)
            Bech32.witness("bc", text) == null -> AddressCheck.Refused(Refusal.CHECKSUM)
            else -> AddressCheck.Valid(AddressKind.BITCOIN, lower)
        }
    }

    /**
     * A Base58 text by the number of bytes it stands for: 32 a Solana address, 64 a Solana secret key, 25 a Bitcoin
     * address of the older kinds (1… and 3…), 37 or 38 from 0x80 or 0xef a private key in WIF.
     */
    private fun base58(text: String): AddressCheck {
        val bytes = Base58.decode(text) ?: return AddressCheck.Refused(Refusal.UNKNOWN)
        val first = bytes.firstOrNull()?.toInt()?.and(BYTE)
        return when {
            bytes.size == SOLANA_KEY -> AddressCheck.Valid(AddressKind.SOLANA, text)
            bytes.size == SOLANA_SECRET -> AddressCheck.Refused(Refusal.PRIVATE_KEY)
            bytes.size in WIF_UNCOMPRESSED..WIF_COMPRESSED && (first == WIF_MAIN || first == WIF_TEST) ->
                AddressCheck.Refused(Refusal.PRIVATE_KEY)
            bytes.size == LEGACY -> legacy(text)
            else -> AddressCheck.Refused(Refusal.UNKNOWN)
        }
    }

    /** A Bitcoin address of the older kinds by its version byte, once its checksum matches. */
    private fun legacy(text: String): AddressCheck =
        when (Base58.decodeChecked(text)?.first()?.toInt()?.and(BYTE)) {
            null -> AddressCheck.Refused(Refusal.CHECKSUM)
            P2PKH, P2SH -> AddressCheck.Valid(AddressKind.BITCOIN, text)
            TEST_P2PKH, TEST_P2SH -> AddressCheck.Refused(Refusal.TEST_NETWORK)
            else -> AddressCheck.Refused(Refusal.UNKNOWN)
        }
}
