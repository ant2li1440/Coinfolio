package com.coinfolio.portfolio.data.wallets

/** What a wallet's QR code says: the address alone, or a link with the address in it, as wallets on a computer show. */
object AddressCode {
    /** The links that ask for a payment to an address: a network's name before it (BIP-21, ERC-681 and their kin). */
    private val PAYMENT = Regex(
        "(?:bitcoin|litecoin|dogecoin|ethereum|solana|tron|ripple|xrpl|xrp|ton|cardano|web\\+cardano|sui|aptos|" +
            "starknet):(?://)?([^?#]*)(?:\\?([^#]*))?.*",
        RegexOption.IGNORE_CASE,
    )

    /** An address with the network it is on before it (CAIP-10): «eip155:1:0x…». */
    private val ON_CHAIN = Regex("[-a-z0-9]{3,8}:[-_a-zA-Z0-9]{1,32}:([-.%a-zA-Z0-9]{20,128})")

    /** Links that connect a wallet to a site, and addresses of sites: no address of a wallet is in them. */
    private val LINK = Regex("(?:wc|tc|https?):.*", RegexOption.IGNORE_CASE)

    /** Whether [code] leads to a site or connects to one. */
    fun isLink(code: String): Boolean = LINK.matches(code.trim())

    /**
     * The address [code] says, still to be checked ([WalletAddresses.check]); the text as it is when it is no link
     * known here. Of a payment in a token it is the address that is paid, not the token's.
     */
    fun address(code: String): String {
        val text = code.trim()
        return ON_CHAIN.matchEntire(text)?.let { it.groupValues[1] }
            ?: PAYMENT.matchEntire(text)?.destructured?.let { (path, asked) -> paid(path, asked) }
            ?: text
    }

    /** The address a payment link pays: of [path], or, when that is a token's transfer, of what is [asked] of it. */
    private fun paid(path: String, asked: String): String =
        asked.split('&').firstOrNull { it.startsWith("address=") && path.endsWith("/transfer") }?.substringAfter('=')
            ?: path.removePrefix("transfer/").removePrefix("pay-").substringBefore('@').substringBefore('/')
}
