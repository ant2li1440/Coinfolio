package com.coinfolio.portfolio.data.wallets

import java.util.Locale

/**
 * Cardano's addresses. A Cardano wallet gives out many payment addresses («addr1…») that all carry the wallet's one
 * stake key: its account («stake1…»). An address is followed as its account, so that one of them shows the whole
 * wallet, and two of them are not counted as two wallets. An address that carries no account is followed as itself.
 */
internal object CardanoAddress {
    private const val PAYMENT = "addr"
    private const val ACCOUNT = "stake"
    private const val TEST = "_test"
    private const val KIND_SHIFT = 4
    private const val NETWORK = 0xf
    private const val BYTE = 0xff
    private const val MAIN = 1

    /** The bytes of a key's or a script's hash, and of the addresses with one and two after the first byte. */
    private const val HASH = 28
    private const val SINGLE = 1 + HASH
    private const val DOUBLE = 1 + 2 * HASH

    /**
     * The kinds of addresses, by the first byte's upper half: from 0 with an account's key, from [WITH_SCRIPT] with an
     * account's script, from [POINTING] with the place an account was written at, from [ALONE] with none, from
     * [LEGACY] of the oldest wallets, written otherwise; from [ACCOUNTS] the accounts themselves.
     */
    private const val WITH_SCRIPT = 2
    private const val POINTING = 4
    private const val ALONE = 6
    private const val LEGACY = 8
    private const val ACCOUNTS = 14

    /** The first byte of an account of a key, and of a script. */
    private const val KEY_ACCOUNT: Byte = 0xe1.toByte()
    private const val SCRIPT_ACCOUNT: Byte = 0xf1.toByte()
    private val WRITTEN = Regex("(addr|stake)(_test)?1[02-9ac-hj-np-z]+", RegexOption.IGNORE_CASE)

    /** Whether [text] is written as a Cardano address, rightly or not. */
    fun looks(text: String): Boolean = WRITTEN.matches(text)

    /** What [text], which [looks] like one, is followed as. */
    fun check(text: String): AddressCheck {
        val lower = text.lowercase(Locale.ROOT)
        val prefix = lower.substringBefore('1')
        val followed = Bech32.bytes(prefix, lower)?.let { followed(prefix, lower, it) }
        return when {
            prefix.endsWith(TEST) -> AddressCheck.Refused(Refusal.TEST_NETWORK)
            followed == null -> AddressCheck.Refused(Refusal.CHECKSUM)
            else -> AddressCheck.Valid(AddressKind.CARDANO, followed)
        }
    }

    /** Whether [address], as [check] gave it, is an account and not a single address. */
    fun isAccount(address: String): Boolean = address.startsWith(ACCOUNT)

    /** The account of the address of [bytes] written as [lower], or itself; null for bytes that are no address. */
    private fun followed(prefix: String, lower: String, bytes: ByteArray): String? {
        val first = bytes.firstOrNull()?.toInt()?.and(BYTE)?.takeIf { it and NETWORK == MAIN } ?: return null
        val kind = first shr KIND_SHIFT
        return if (prefix == PAYMENT) {
            payment(kind, lower, bytes)
        } else {
            lower.takeIf { kind >= ACCOUNTS && bytes.size == SINGLE }
        }
    }

    private fun payment(kind: Int, lower: String, bytes: ByteArray): String? = when {
        kind < POINTING && bytes.size == DOUBLE -> {
            val account = if (kind < WITH_SCRIPT) KEY_ACCOUNT else SCRIPT_ACCOUNT
            Bech32.encode(ACCOUNT, byteArrayOf(account) + bytes.copyOfRange(SINGLE, DOUBLE))
        }
        kind in POINTING until ALONE && bytes.size > SINGLE -> lower
        kind in ALONE until LEGACY && bytes.size == SINGLE -> lower
        else -> null
    }
}
