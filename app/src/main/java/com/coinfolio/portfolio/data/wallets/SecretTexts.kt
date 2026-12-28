package com.coinfolio.portfolio.data.wallets

/**
 * Tells the texts that own a wallet — recovery words and private keys — from public addresses, so that one pasted by
 * mistake is refused, wiped from the field, never kept and never sent anywhere. What only looks like a secret is
 * refused as one too: a wrong warning costs less than a kept key.
 */
internal object SecretTexts {
    private const val MIN_WORDS = 12
    private const val SOLANA_SECRET = 64
    private const val BYTE = 0xff
    private val SPACES = Regex("[\\s\u3000]+")
    private val WORD = Regex("\\p{L}+")

    /** 64 hex digits; after «0x» they may be an address too ([Refusal.UNCLEAR]). */
    private val HEX_KEY = Regex("\\p{XDigit}{64}")
    private val KEY_PAIR = Regex("\\[\\s*\\d{1,3}(\\s*,\\s*\\d{1,3}){63}\\s*]")

    /**
     * Extended private keys: Bitcoin's (xprv and its kin), Litecoin's (Ltpv, Mtpv) and Dogecoin's (dgpv), alone or
     * within a descriptor («wpkh(xprv…)»).
     */
    private val EXTENDED = Regex("([xyzYZtuv]prv|[LM]tpv|dgpv)[1-9A-HJ-NP-Za-km-z]{107}")

    /** The XRP Ledger's seeds: a family seed, and one of the newer kind of keys. */
    private val XRP_SEED = Regex("s(Ed)?[1-9A-HJ-NP-Za-km-z]{28}")

    /** The private keys that say so themselves: Sui's, Aptos's and Cardano's. */
    private val NAMED = Regex(
        "suiprivkey1.+|(ed25519|secp256k1)-priv-.+|(xprv|[a-z0-9_]+_x?sk)1.+",
        RegexOption.IGNORE_CASE,
    )

    /** The XRP Ledger's secret numbers: eight rows of six digits, lettered or not. */
    private const val XRP_ROWS = 8
    private const val XRP_ROW = 6
    private val NUMBER = Regex("\\d+")

    /** A private key in WIF, checksum included: how many bytes it is, and its first byte by network. */
    private const val WIF = 37
    private const val WIF_COMPRESSED = 38
    private const val WIF_BITCOIN = 0x80
    private const val WIF_LITECOIN = 0xb0
    private const val WIF_DOGECOIN = 0x9e
    private const val WIF_TEST = 0xef
    private const val WIF_DOGECOIN_TEST = 0xf1
    private val WIF_FIRST = setOf(WIF_BITCOIN, WIF_LITECOIN, WIF_DOGECOIN, WIF_TEST, WIF_DOGECOIN_TEST)

    /** Twelve words or more of letters only, numbered or not: recovery words, in any language. */
    fun isWords(text: String): Boolean = text.split(SPACES).count { WORD.matches(it) } >= MIN_WORDS

    /**
     * Whether [text] is a private key of a network whose addresses are followed: 64 hex digits, a key file's 64
     * numbers, an extended private key, WIF, Solana's secret key, the XRP Ledger's seeds and secret numbers.
     */
    fun isKey(text: String): Boolean = LOOKS.any { it.matches(text) } || EXTENDED.containsMatchIn(text) ||
        NUMBER.findAll(text).map { it.value.length }.toList() == List(XRP_ROWS) { XRP_ROW } ||
        isKeyBytes(Base58.decode(text))

    private fun isKeyBytes(bytes: ByteArray?): Boolean {
        val first = bytes?.firstOrNull()?.toInt()?.and(BYTE)
        return bytes?.size == SOLANA_SECRET || bytes?.size in WIF..WIF_COMPRESSED && first in WIF_FIRST
    }

    private val LOOKS = listOf(HEX_KEY, KEY_PAIR, EXTENDED, XRP_SEED, NAMED)
}
