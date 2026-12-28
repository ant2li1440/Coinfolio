package com.coinfolio.portfolio.data.wallets

/**
 * How an account writes its addresses, each with the [purpose] its path begins with (BIP-84, 49, 44 and 86). Looked
 * for in this order when the key does not tell.
 */
internal enum class Script(val purpose: String) { SEGWIT("84"), NESTED("49"), LEGACY("44"), TAPROOT("86") }

/**
 * The public key of a Bitcoin or Litecoin account («xpub…» and its kin): every address of the account is worked out
 * of it on this phone. The key itself is never sent anywhere: whoever has it sees every payment of the account, though
 * they cannot spend anything.
 *
 * A key is written in Base58Check with four bytes that name the network and, for some, how the addresses are written
 * (SLIP-132); wallets also write it with its path before it («[…/84'/0'/0']xpub…») or as a descriptor (BIP-380:
 * «wpkh(…)»), which tell the rest. «xpub» itself is written for any of them: [script] is then null.
 */
internal class AccountKey private constructor(
    val kind: AddressKind,
    val script: Script?,
    private val body: ByteArray,
    private val key: ExtendedKey,
) {
    /** The ways its addresses may be written, the likeliest first. */
    val scripts: List<Script>
        get() = script?.let { listOf(it) } ?: Script.entries.filter { it in FORMS.getValue(kind) }

    /** The key as it is kept, the one way it is written here: the form of its [script] alone. */
    val text: String
        get() {
            val form = FORMS.getValue(kind).getValue(script)
            return form.head + Base58.encodeChecked(form.version + body) + ")".repeat(form.head.count { it == '(' })
        }

    /** The keys of the addresses given out for payments ([change] false), or of those the change comes back to. */
    fun branch(change: Boolean): ExtendedKey = key.child(if (change) 1 else 0)

    /** The address of [key], a child of a [branch], written as [script]. */
    fun address(script: Script, key: ExtendedKey): String {
        val network = NETWORKS.getValue(kind)
        return when (script) {
            Script.LEGACY -> Base58.encodeChecked(byteArrayOf(network.key) + Hashes.hash160(key.bytes))
            Script.NESTED -> {
                val witness = byteArrayOf(0, PROGRAM) + Hashes.hash160(key.bytes)
                Base58.encodeChecked(byteArrayOf(network.script) + Hashes.hash160(witness))
            }
            Script.SEGWIT -> Bech32.segwit(network.prefix, 0, Hashes.hash160(key.bytes))
            Script.TAPROOT -> Bech32.segwit(network.prefix, 1, key.taproot())
        }
    }

    /** Whether this is [other]'s key, however the two are written. */
    fun sameAs(other: AccountKey): Boolean =
        kind == other.kind && body.takeLast(KEY + CODE) == other.body.takeLast(KEY + CODE)

    /** How a network writes addresses: the first byte of one to a key and of one to a script, and segwit's prefix. */
    private class Written(val key: Byte, val script: Byte, val prefix: String)

    /** How a key is written: what stands before it, and its first four bytes. */
    private class Form(val head: String, version: String) {
        val version: ByteArray = bytes(version)
    }

    companion object {
        private const val VERSION = 4
        private const val CODE = 32
        private const val KEY = 33
        private const val LENGTH = 78
        private const val PROGRAM: Byte = 20
        private const val HEX = 16

        private const val XPUB = "0488b21e"
        private const val YPUB = "049d7cb2"
        private const val ZPUB = "04b24746"
        private const val LTUB = "019da462"
        private const val MTUB = "01b26ef6"

        private val NETWORKS = mapOf(
            AddressKind.BITCOIN to Written(0x00, 0x05, "bc"),
            AddressKind.LITECOIN to Written(0x30, 0x32, "ltc"),
        )

        /** How the keys of each network are kept, by how their addresses are written. */
        private val FORMS: Map<AddressKind, Map<Script?, Form>> = mapOf(
            AddressKind.BITCOIN to mapOf(
                null to Form("", XPUB),
                Script.LEGACY to Form("pkh(", XPUB),
                Script.NESTED to Form("", YPUB),
                Script.SEGWIT to Form("", ZPUB),
                Script.TAPROOT to Form("tr(", XPUB),
            ),
            AddressKind.LITECOIN to mapOf(
                null to Form("", LTUB),
                Script.LEGACY to Form("pkh(", LTUB),
                Script.NESTED to Form("", MTUB),
                Script.SEGWIT to Form("wpkh(", LTUB),
            ),
        )

        /** What a key's first four bytes tell. */
        private val VERSIONS = mapOf(
            XPUB to (AddressKind.BITCOIN to null),
            YPUB to (AddressKind.BITCOIN to Script.NESTED),
            ZPUB to (AddressKind.BITCOIN to Script.SEGWIT),
            LTUB to (AddressKind.LITECOIN to null),
            MTUB to (AddressKind.LITECOIN to Script.NESTED),
        )

        /** The test networks' first bytes: tpub, upub and vpub. */
        private val TEST_VERSIONS = setOf("043587cf", "044a5262", "045f1cf6")

        /** The networks by their number in a path (SLIP-44). */
        private val COINS = mapOf("0" to AddressKind.BITCOIN, "2" to AddressKind.LITECOIN)
        private val WRAPPERS = mapOf(
            "pkh(" to Script.LEGACY,
            "sh(wpkh(" to Script.NESTED,
            "wpkh(" to Script.SEGWIT,
            "tr(" to Script.TAPROOT,
        )
        private const val ENCODED = "([xyzYZtuv]pub|[LM]tub|dgub)[1-9A-HJ-NP-Za-km-z]{107}"

        /** A descriptor or a key alone: the wrapper, the path, the key, and which of its children are meant. */
        private val WRITTEN = Regex(
            "(pkh\\(|sh\\(wpkh\\(|wpkh\\(|tr\\()?(\\[\\p{XDigit}{8}((?:/\\d{1,10}['hH]?)*)])?($ENCODED)" +
                "(/(<0;1>|[01])/\\*)?\\)*(#[a-z0-9]{8})?",
        )

        private fun bytes(hex: String) = hex.chunked(2) { it.toString().toInt(HEX).toByte() }.toByteArray()

        /** Whether [text] is written as an account's key, rightly or not, of a network followed here or not. */
        fun looks(text: String): Boolean = WRITTEN.matches(text)

        /** What [text], which [looks] like one, is followed as; [told] is the network its owner said it is of. */
        fun check(text: String, told: AddressKind?): AddressCheck {
            val payload = WRITTEN.matchEntire(text)?.let { payload(it.groupValues) }
            val key = parse(text, told)
            return when {
                payload == null -> AddressCheck.Refused(Refusal.CHECKSUM)
                payload.copyOf(VERSION).hex() in TEST_VERSIONS -> AddressCheck.Refused(Refusal.TEST_NETWORK)
                key == null -> AddressCheck.Refused(Refusal.EXTENDED_KEY)
                else -> AddressCheck.Valid(key.kind, key.text)
            }
        }

        /** The account's key written as [text]; null when it is none that is followed here. */
        fun parse(text: String, told: AddressKind? = null): AccountKey? =
            WRITTEN.matchEntire(text)?.let { parse(it.groupValues, told) }

        private fun parse(groups: List<String>, told: AddressKind?): AccountKey? {
            val payload = payload(groups)
            val (named, form) = payload?.let { VERSIONS[it.copyOf(VERSION).hex()] } ?: return null
            // What stands around the key tells more than its first letters, which some wallets write for any account.
            val path = groups[PATH_GROUP].split('/').map { it.trimEnd('\'', 'h', 'H') }.filter { it.isNotEmpty() }
            val kind = if (path.size > 1) COINS[path[1]] else told.takeIf { it in FORMS } ?: named
            val purpose = Script.entries.firstOrNull { it.purpose == path.firstOrNull() }
            return of(kind, WRAPPERS[groups[1]] ?: purpose ?: form, payload.copyOfRange(VERSION, LENGTH))
        }

        /** What the key among [groups] says, its checksum taken off; null when that is wrong. */
        private fun payload(groups: List<String>): ByteArray? =
            Base58.decodeChecked(groups[ENCODED_GROUP])?.takeIf { it.size == LENGTH }

        private fun of(kind: AddressKind?, script: Script?, body: ByteArray): AccountKey? {
            val key = body.copyOfRange(body.size - KEY, body.size)
            val code = body.copyOfRange(body.size - KEY - CODE, body.size - KEY)
            val followed = kind?.takeIf { FORMS[it]?.containsKey(script) == true } ?: return null
            return ExtendedKey.of(key, code)?.let { AccountKey(followed, script, body, it) }
        }

        /** Whether [one] and [other] are one account's key, however each is written. */
        fun same(one: String, other: String): Boolean {
            val key = parse(one)
            return key != null && parse(other)?.sameAs(key) == true
        }

        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

        private const val PATH_GROUP = 3
        private const val ENCODED_GROUP = 4
    }
}
