package com.coinfolio.portfolio.data.wallets

import java.util.Locale

/** The networks an address can belong to: [EVM] is every network that shares Ethereum's addresses, the others one. */
enum class AddressKind { BITCOIN, EVM, SOLANA, LITECOIN, DOGECOIN, TRON, XRP, TON, CARDANO, SUI, APTOS, STARKNET }

/** Why a typed text is not taken as an address to follow. */
enum class Refusal {
    /** Nothing was typed. */
    EMPTY,

    /** Recovery words: whoever has them owns the wallet. */
    SECRET_WORDS,

    /** A private key of any kind ([SecretTexts.isKey]): whoever has it owns the wallet. */
    PRIVATE_KEY,

    /** An address of Sui, Aptos or Starknet or a private key: they are written alike, only the owner can tell. */
    UNCLEAR,

    /** The public key of an account the app does not follow: of several owners, of Dogecoin, of another network. */
    EXTENDED_KEY,

    /** An address of a test network, whose coins are worth nothing. */
    TEST_NETWORK,

    /** An address whose balance only its owner can see: one of Litecoin's MWEB. */
    HIDDEN,

    /** An address with a mistyped character: its checksum does not match. */
    CHECKSUM,

    /** Not an address of a network the app follows. */
    UNKNOWN,
    ;

    companion object {
        /** Refusals of a text that gives the wallet away: it is kept nowhere, and wiped from a field at once. */
        val SECRETS = setOf(SECRET_WORDS, PRIVATE_KEY)
    }
}

/** What a text typed as an address turned out to be. */
sealed interface AddressCheck {
    /**
     * An address of [kind], written as [text] is kept and shown: an Ethereum-like one with the letter case of its
     * checksum (EIP-55), one in Bech32 in lower case, a Cardano one as its account, one on TON as wallets show it, one
     * of [HexAddress] with all its digits, an account's key as [AccountKey.text], others as typed.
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
    private const val SOLANA_KEY = 32

    /** The bytes of the addresses that name their network in the first one: that byte, twenty more, the checksum. */
    private const val NAMED = 25
    private const val CHECK = 4
    private const val BYTE = 0xff
    private const val NIBBLE_BITS = 4
    private const val NIBBLE = 0xf
    private const val UPPER_FROM = 8

    /** The first byte of an address in Base58Check: to one key, or (the scripts') to several. */
    private const val BITCOIN_KEY = 0x00
    private const val BITCOIN_SCRIPT = 0x05
    private const val LITECOIN_KEY = 0x30
    private const val LITECOIN_SCRIPT = 0x32
    private const val DOGECOIN_KEY = 0x1e
    private const val DOGECOIN_SCRIPT = 0x16
    private const val TRON = 0x41
    private const val TEST_KEY = 0x6f
    private const val TEST_SCRIPT = 0xc4
    private const val LITECOIN_TEST_SCRIPT = 0x3a
    private const val DOGECOIN_TEST_KEY = 0x71

    /** The networks by that byte. Litecoin once shared Bitcoin's 3…: such an address is taken as Bitcoin's. */
    private val FIRST_BYTES = mapOf(
        BITCOIN_KEY to AddressKind.BITCOIN,
        BITCOIN_SCRIPT to AddressKind.BITCOIN,
        LITECOIN_KEY to AddressKind.LITECOIN,
        LITECOIN_SCRIPT to AddressKind.LITECOIN,
        DOGECOIN_KEY to AddressKind.DOGECOIN,
        DOGECOIN_SCRIPT to AddressKind.DOGECOIN,
        TRON to AddressKind.TRON,
    )
    private val TEST_FIRST_BYTES = setOf(TEST_KEY, TEST_SCRIPT, LITECOIN_TEST_SCRIPT, DOGECOIN_TEST_KEY)
    private val EVM = Regex("0[xX]\\p{XDigit}{40}")
    private val BECH32 = Regex("(bc|tb|bcrt|ltc|tltc|rltc|ltcmweb|tmweb)1.*", RegexOption.IGNORE_CASE)
    private val BECH32_KINDS = mapOf("bc" to AddressKind.BITCOIN, "ltc" to AddressKind.LITECOIN)
    private val HIDDEN = setOf("ltcmweb", "tmweb")
    private val XRP = Regex("r[1-9A-HJ-NP-Za-km-z]{24,34}")

    /**
     * What [typed] is, the spaces around it dropped: an address, or an account's public key ([AccountKey]). [told] is
     * the network its owner said it is of, needed only for those of [HexAddress.KINDS]: without it their addresses are
     * [Refusal.UNCLEAR].
     */
    fun check(typed: String, told: AddressKind? = null): AddressCheck {
        val text = typed.trim()
        return when {
            text.isEmpty() -> AddressCheck.Refused(Refusal.EMPTY)
            SecretTexts.isWords(text) -> AddressCheck.Refused(Refusal.SECRET_WORDS)
            SecretTexts.isKey(text) -> AddressCheck.Refused(Refusal.PRIVATE_KEY)
            AccountKey.looks(text) -> AccountKey.check(text, told)
            told != null && told in HexAddress.KINDS -> HexAddress.check(text, told)
            HexAddress.looks(text) -> AddressCheck.Refused(Refusal.UNCLEAR)
            EVM.matches(text) -> evm(text.substring(2))
            BECH32.matches(text) -> bech32(text)
            CardanoAddress.looks(text) -> CardanoAddress.check(text)
            TonAddress.looks(text) -> ton(text)
            XRP.matches(text) -> xrp(text)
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

    /** A segwit address of Bitcoin («bc1…») or Litecoin («ltc1…»), when its checksum matches. */
    private fun bech32(text: String): AddressCheck {
        val lower = text.lowercase(Locale.ROOT)
        val prefix = lower.substringBefore('1')
        val kind = BECH32_KINDS[prefix]
        return when {
            prefix in HIDDEN -> AddressCheck.Refused(Refusal.HIDDEN)
            kind == null -> AddressCheck.Refused(Refusal.TEST_NETWORK)
            Bech32.witness(prefix, text) == null -> AddressCheck.Refused(Refusal.CHECKSUM)
            else -> AddressCheck.Valid(kind, lower)
        }
    }

    /** An address of the XRP Ledger: Base58Check in its own alphabet, of twenty bytes after a zero one. */
    private fun xrp(text: String): AddressCheck {
        val account = Base58.decodeChecked(text, Base58.RIPPLE)
        val right = account?.size == NAMED - CHECK && account.first() == 0.toByte()
        return if (right) AddressCheck.Valid(AddressKind.XRP, text) else AddressCheck.Refused(Refusal.CHECKSUM)
    }

    /** An address on TON, written as wallets show it. */
    private fun ton(text: String): AddressCheck {
        val address = TonAddress.parse(text)
        return when {
            address == null -> AddressCheck.Refused(Refusal.CHECKSUM)
            address.test -> AddressCheck.Refused(Refusal.TEST_NETWORK)
            else -> AddressCheck.Valid(AddressKind.TON, address.friendly)
        }
    }

    /**
     * A Base58 text by the number of bytes it stands for: 32 a Solana address, which has no checksum; 25 an address
     * of a network that names itself in the first byte.
     */
    private fun base58(text: String): AddressCheck = when (Base58.decode(text)?.size) {
        SOLANA_KEY -> AddressCheck.Valid(AddressKind.SOLANA, text)
        NAMED -> named(text)
        else -> AddressCheck.Refused(Refusal.UNKNOWN)
    }

    /** An address by its first byte, once its checksum matches. */
    private fun named(text: String): AddressCheck {
        val first = Base58.decodeChecked(text)?.first()?.toInt()?.and(BYTE)
        val kind = FIRST_BYTES[first]
        return when {
            first == null -> AddressCheck.Refused(Refusal.CHECKSUM)
            kind != null -> AddressCheck.Valid(kind, text)
            first in TEST_FIRST_BYTES -> AddressCheck.Refused(Refusal.TEST_NETWORK)
            else -> AddressCheck.Refused(Refusal.UNKNOWN)
        }
    }
}
