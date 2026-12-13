package com.coinfolio.portfolio.data.wallets

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a text typed as an address is. The Bitcoin addresses are those of the Bitcoin wiki and BIP-350, the Ethereum
 * ones those of EIP-55, the keys those of the Bitcoin wiki (WIF) and BIP-32 (test vector 1); each Base58Check one
 * was checked with an independent decoder (Python) before it was written here, and the regtest address was encoded
 * with BIP-173's algorithm in Python from the program of BIP-173's first address.
 */
class WalletAddressesTest {
    private fun valid(kind: AddressKind, text: String) = AddressCheck.Valid(kind, text)

    private fun refused(refusal: Refusal) = AddressCheck.Refused(refusal)

    private fun checked(vararg texts: String) = texts.map { WalletAddresses.check(it) }

    @Test fun bitcoinAddressesOfEveryKindAreFollowed() {
        assertEquals(
            listOf(
                valid(AddressKind.BITCOIN, "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"),
                valid(AddressKind.BITCOIN, "3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy"),
                valid(AddressKind.BITCOIN, "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"),
                valid(AddressKind.BITCOIN, "bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0"),
                valid(AddressKind.BITCOIN, "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"),
            ),
            checked(
                "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa",
                "3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy",
                "BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4",
                "bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0",
                " \n1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa\t ",
            ),
        )
    }

    /** One wrong character, the wrong checksum kind for the version, a program of the wrong size, mixed case. */
    @Test fun aMistypedBitcoinAddressIsCaught() {
        assertEquals(
            List(6) { refused(Refusal.CHECKSUM) },
            checked(
                "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb",
                "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5",
                "bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqh2y7hd",
                "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kemeawh",
                "BC1QR508D6QEJXTDG4Y5R3ZARVARYV98GJ9P",
                "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kV8F3T4",
            ),
        )
    }

    @Test fun testNetworkAddressesAreRefused() {
        assertEquals(
            List(4) { refused(Refusal.TEST_NETWORK) },
            checked(
                "tb1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3q0sl5k7",
                "bcrt1qw508d6qejxtdg4y5r3zarvary0c5xw7kygt080",
                "mipcBbFg9gMiCh81Kj8tqqdgoZub1ZJRfn",
                "2MzQwSSnBHWHqSAqtTVQ6v47XtaisrJa1Vc",
            ),
        )
    }

    /** Checksummed as written, or all in one case and then given the checksum's case; a wrong case is caught. */
    @Test fun ethereumAddressesAreFollowedWithTheirChecksum() {
        val eip55 = listOf(
            "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
            "0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359",
            "0xdbF03B407c01E7cD3CBea99509d93f8DDDC8C6FB",
            "0xD1220A0cf47c7B9Be7A2E6BA89F429762e7b9aDb",
            "0x52908400098527886E0F7030069857D2E4169EE7",
            "0xde709f2102306220921060314715629080e2fb77",
        )
        assertEquals(eip55.map { valid(AddressKind.EVM, it) }, checked(*eip55.toTypedArray()))
        val written = valid(AddressKind.EVM, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed")
        assertEquals(
            listOf(written, written, written, refused(Refusal.CHECKSUM)),
            checked(
                "0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed",
                "0X5AAEB6053F3E94C9B9A09F33669435E7EF1BEAED",
                "0x5AAEB6053F3E94C9B9A09F33669435E7EF1BEAED",
                "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAeD",
            ),
        )
    }

    /** Any text standing for 32 bytes in Base58: Solana keeps no checksum in its addresses. */
    @Test fun solanaAddressesAreFollowedAsTyped() {
        val addresses = listOf(
            "11111111111111111111111111111111",
            "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA",
            "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
        )
        assertEquals(addresses.map { valid(AddressKind.SOLANA, it) }, checked(*addresses.toTypedArray()))
    }

    /**
     * Recovery words in any number from twelve, split by any spaces or lines, numbered as a backup card numbers
     * them, in any language; eleven words, or twelve numbers, are not.
     */
    @Test fun recoveryWordsAreRefused() {
        val twelve = List(11) { "abandon" } + "about"
        assertEquals(
            List(5) { refused(Refusal.SECRET_WORDS) } + List(2) { refused(Refusal.UNKNOWN) },
            checked(
                twelve.joinToString(" "),
                (List(23) { "abandon" } + "art").joinToString("\n"),
                twelve.joinToString("\u3000"),
                List(12) { "слово" }.joinToString("  "),
                twelve.mapIndexed { index, word -> "${index + 1}. $word" }.joinToString("\n"),
                twelve.drop(1).joinToString(" "),
                (1..12).joinToString(" "),
            ),
        )
    }

    /** Hex with or without 0x, Bitcoin's WIF (both kinds), xprv, Solana's secret key and its key file. */
    @Test fun privateKeysAreRefused() {
        val hex = "0c28fca386c7a227600b2fe50b7cae11ec86d3bf1fbe471be89827e19d72aa1d"
        assertEquals(
            List(7) { refused(Refusal.PRIVATE_KEY) },
            checked(
                hex,
                "0x" + hex.uppercase(),
                "5HueCGU8rMjxEXxiPuD5BDku4MkFqeZyd4dZ1jvhTVqvbTLvyTJ",
                "KwdMAjGmerYanjeui5SHS7JkmpZvVipYvB2LJGU1ZxJwYvP98617",
                "xprv9s21ZrQH143K3QTDL4LXw2F7HEK3wJUD2nW2nRk4stbPy6cq3jPPqjiChkVvvNKmPGJxWUtg6" +
                    "LnF5kejMRNNU3TGtRBeJgk33yuGBxrMPHi",
                "2Ana1pUpv2ZbMVkwF5FXapYeBEjdxDatLn7nvJkhgTSXbs59SyZSx866bXirPgj8QQVB57uxHJBG1YFvkRbFj4T",
                (1..64).joinToString(",", "[", "]"),
            ),
        )
    }

    @Test fun anExtendedPublicKeyIsNotFollowedYet() {
        assertEquals(
            listOf(refused(Refusal.EXTENDED_KEY)),
            checked(
                "xpub661MyMwAqRbcFtXgS5sYJABqqG9YLmC4Q1Rdap9gSE8NqtwybGhePY2gZ29ESFjqJoCu1Rupje8" +
                    "YtGqsefD265TMg7usUDFdp6W1EGMcet8",
            ),
        )
    }

    /** Nothing, a name, a short hex, a Base58 text of 31 bytes, a character outside Base58. */
    @Test fun otherTextsAreNotAddresses() {
        assertEquals(
            List(2) { refused(Refusal.EMPTY) } + List(4) { refused(Refusal.UNKNOWN) },
            checked(
                "",
                "  \n ",
                "vitalik.eth",
                "0x52908400098527886E0F7030069857D2E4169EE",
                "1111111111111111111111111111111",
                "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfN0",
            ),
        )
    }
}
