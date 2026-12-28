package com.coinfolio.portfolio.data.wallets

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a text typed as an address is. The Bitcoin addresses are those of the Bitcoin wiki and BIP-350, the Ethereum
 * ones those of EIP-55, the keys those of the Bitcoin wiki (WIF) and BIP-32 (test vector 1); each Base58Check one
 * was checked with an independent decoder (Python) before it was written here, and the regtest address was encoded
 * with BIP-173's algorithm in Python from the program of BIP-173's first address. The other networks' addresses and
 * keys were encoded in Python too, from the bytes 1, 2, 3… after each network's own first byte.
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

    /** Each network names itself: Litecoin's L…, M… and ltc1…, Dogecoin's D… and 9…, Tron's T…, the XRP Ledger's r…. */
    @Test fun theOtherNetworksAddressesAreFollowed() {
        assertEquals(
            listOf(
                valid(AddressKind.LITECOIN, "LKKHMBjCU89fyFNgSRprDoD8Jb25N8uWvd"),
                valid(AddressKind.LITECOIN, "M7zVKQKmtV5Rc7erVGVVC3khZbXxsS5HEX"),
                valid(AddressKind.LITECOIN, "ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea"),
                valid(AddressKind.DOGECOIN, "D5ERdEN1gsouFSs7zsq7VYJxyWP6dP28H1"),
                valid(AddressKind.DOGECOIN, "9rXbkMyi1S6thykRoXAZcY8fwUKYsy6cXE"),
                valid(AddressKind.TRON, "TA4Y62o6YC2Zsck9rZVGTvqW1AQ7X9zTnj"),
                valid(AddressKind.XRP, "raLnyR4PTuc5SgXGHqYA894a4eoKqoFwu"),
                valid(AddressKind.XRP, "rrrrrrrrrrrrrrrrrrrrBZbvji"),
            ),
            checked(
                "LKKHMBjCU89fyFNgSRprDoD8Jb25N8uWvd",
                "M7zVKQKmtV5Rc7erVGVVC3khZbXxsS5HEX",
                "LTC1QG42TKWUUXEFUTZXEZDKDEL39GFSTUAP288MFEA",
                "D5ERdEN1gsouFSs7zsq7VYJxyWP6dP28H1",
                "9rXbkMyi1S6thykRoXAZcY8fwUKYsy6cXE",
                "TA4Y62o6YC2Zsck9rZVGTvqW1AQ7X9zTnj",
                "raLnyR4PTuc5SgXGHqYA894a4eoKqoFwu",
                "rrrrrrrrrrrrrrrrrrrrBZbvji",
            ),
        )
    }

    /** One wrong character in each; test networks; Litecoin's hidden addresses. */
    @Test fun theOtherNetworksWrongAddressesAreRefused() {
        assertEquals(
            List(5) { refused(Refusal.CHECKSUM) } + List(4) { refused(Refusal.TEST_NETWORK) } +
                refused(Refusal.HIDDEN),
            checked(
                "LKKHMBjCU89fyFNgSRprDoD8Jb25N8uWve",
                "ltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfeq",
                "D5ERdEN1gsouFSs7zsq7VYJxyWP6dP28H2",
                "TA4Y62o6YC2Zsck9rZVGTvqW1AQ7X9zTnk",
                "raLnyR4PTuc5SgXGHqYA894a4eoKqoFwv",
                "nUHVMF6vcrGd8RSK2hUZjwuGDNmPeNoBRb",
                "QLhKCGi5ZvnS9amYgdA353vzbdbWYBoxD8",
                "tltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea",
                "rltc1qg42tkwuuxefutzxezdkdel39gfstuap288mfea",
                "ltcmweb1qqg42tkwuuxefutzxezdkdel39gfstuap288mfea",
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

    /** On TON «UQ…» and «EQ…» are one address, as is the node's «0:…»; it is followed as wallets show it. */
    @Test fun tonAddressesAreFollowedAsWalletsShowThem() {
        val address = valid(AddressKind.TON, "UQABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIKLE")
        val master = valid(AddressKind.TON, "Uf8BAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIF2M")
        val hash = "0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20"
        assertEquals(
            List(4) { address } + List(2) { master } +
                valid(AddressKind.TON, "UQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_p0p") +
                List(2) { refused(Refusal.TEST_NETWORK) } + List(2) { refused(Refusal.CHECKSUM) },
            checked(
                "UQABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIKLE",
                "EQABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIP8B",
                "0:$hash",
                "0:${hash.uppercase()}",
                "Ef8BAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIABJ",
                "-1:$hash",
                "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id/sDs",
                "kQABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIESL",
                "0QABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIBlO",
                "UQABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIKLF",
                "EgABAgMEBQYHCAkKCwwNDg8QERITFBUWFxgZGhscHR4fIEtP".replaceFirst("Eg", "EQ"),
            ),
        )
    }

    /** The addresses of CIP-19: those with an account are followed as the account, whichever of them is pasted. */
    @Test fun cardanoAddressesAreFollowedAsTheirAccounts() {
        val account = valid(AddressKind.CARDANO, "stake1uyehkck0lajq8gr28t9uxnuvgcqrc6070x3k9r8048z8y5gh6ffgw")
        val script = valid(AddressKind.CARDANO, "stake178phkx6acpnf78fuvxn0mkew3l0fd058hzquvz7w36x4gtcccycj5")
        val alone = listOf(
            "addr1gx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer5pnz75xxcrzqf96k",
            "addr1vx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzers66hrl8",
            "addr1w8phkx6acpnf78fuvxn0mkew3l0fd058hzquvz7w36x4gtcyjy7wx",
        )
        val written = """
            addr1qx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3n0d3vllmyqwsx5wktcd8cc3sq835lu7drv2xwl2wywfgse35a3x
            addr1z8phkx6acpnf78fuvxn0mkew3l0fd058hzquvz7w36x4gten0d3vllmyqwsx5wktcd8cc3sq835lu7drv2xwl2wywfgs9yc0hh
            stake1uyehkck0lajq8gr28t9uxnuvgcqrc6070x3k9r8048z8y5gh6ffgw
            STAKE1UYEHKCK0LAJQ8GR28T9UXNUVGCQRC6070X3K9R8048Z8Y5GH6FFGW
            addr1yx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzerkr0vd4msrxnuwnccdxlhdjar77j6lg0wypcc9uar5d2shs2z78ve
            addr1x8phkx6acpnf78fuvxn0mkew3l0fd058hzquvz7w36x4gt7r0vd4msrxnuwnccdxlhdjar77j6lg0wypcc9uar5d2shskhj42g
            stake178phkx6acpnf78fuvxn0mkew3l0fd058hzquvz7w36x4gtcccycj5
        """.trimIndent().lines()
        assertEquals(
            List(4) { account } + List(3) { script } + alone.map { valid(AddressKind.CARDANO, it) },
            checked(*(written + alone).toTypedArray()),
        )
    }

    /** A test network's two, a wrong character, a wrong size, the test network's mark, and kinds that do not fit. */
    @Test fun wrongCardanoAddressesAreRefused() {
        assertEquals(
            List(2) { refused(Refusal.TEST_NETWORK) } + List(5) { refused(Refusal.CHECKSUM) },
            checked(
                "addr_test1qz2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzer3n0d3vllmyqwsx5wktcd8cc3sq835lu7drv2" +
                    "xwl2wywfgs68faae",
                "stake_test1uqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qxv6kln",
                "addr1vx2fxv2umyhttkxyxp8x0dlpdt3k6cwng5pxj3jhsydzers66hrl9",
                "addr1qyqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qz42jwu",
                "addr1vqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qa7qr8m",
                "stake1vyqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qm5x58w",
                "addr1syqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8qc8ujju",
            ),
        )
    }

    /**
     * Sui, Aptos and Starknet write addresses as a private key is written: such a text is an address only of the
     * network its owner says it is of. Without «0x» it is always a key.
     */
    @Test fun anAddressThatMayBeAKeyIsOnlyFollowedOnTheNetworkItsOwnerSays() {
        val sui = "0x2F7fe60029c6cea307f1b1ef07a42b6a41055b46c95379d5636143f7451b584e"
        val starknet = "0x1176a1bd84444c89232ec27754698e5d2e7e1a7f1539f12027f28b23ec9f3d8"
        assertEquals(List(3) { refused(Refusal.UNCLEAR) }, checked(sui, starknet, "0x" + "1".repeat(41)))

        val whole = "0x01176a1bd84444c89232ec27754698e5d2e7e1a7f1539f12027f28b23ec9f3d8"
        fun told(kind: AddressKind, vararg texts: String) = texts.map { WalletAddresses.check(it, kind) }
        assertEquals(
            listOf(valid(AddressKind.SUI, sui.lowercase()), refused(Refusal.UNKNOWN)),
            told(AddressKind.SUI, " $sui ", starknet),
        )
        assertEquals(
            listOf(valid(AddressKind.APTOS, sui.lowercase()), valid(AddressKind.APTOS, whole)),
            told(AddressKind.APTOS, sui, starknet),
        )
        val end = "0x800000000000011000000000000000000000000000000000000000000000001"
        assertEquals(
            listOf(valid(AddressKind.STARKNET, whole), valid(AddressKind.STARKNET, whole)) +
                valid(AddressKind.STARKNET, "0x0" + end.drop(2).dropLast(1) + "0") +
                List(3) { refused(Refusal.UNKNOWN) },
            told(AddressKind.STARKNET, starknet, whole, end.dropLast(1) + "0", end, sui, "0x0"),
        )
        assertEquals(
            HexAddress.KINDS.map { listOf(refused(Refusal.PRIVATE_KEY), refused(Refusal.EMPTY)) },
            HexAddress.KINDS.map { told(it, sui.drop(2), " ") },
        )
    }

    /** The private keys of these networks that say so themselves. */
    @Test fun namedPrivateKeysAreRefused() {
        val hex = "0c28fca386c7a227600b2fe50b7cae11ec86d3bf1fbe471be89827e19d72aa1d"
        val keys = listOf(
            "suiprivkey1qqqsyqcyq5rqwzqfpg9scrgwpugpzysnzs23v9ccrydpk8p3xgengr7z5p3",
            "ed25519-priv-0x$hex",
            "secp256k1-priv-0x$hex",
            "addr_sk1qypqxpq9qcrsszg2pvxq6rs0zqg3yyc5z5tpwxqergd3cvfjxv6qwnjkrv",
            "ed25519_sk1qypqxpq9qcrsszg2pvxq6rs0zqg3yyc5z5tpwxqergd3cvfjxv6q4k2sez",
            "root_xsk1qypqxpq9qcrsszg2pvxq6rs0zqg3yyc5z5tpwxqergd3cvfjxv6q4k2sez",
            "xprv1qypqxpq9qcrsszg2pvxq6rs0zqg3yyc5z5tpwxqergd3cvfjxv6q4k2sez",
        )
        assertEquals(keys.map { refused(Refusal.PRIVATE_KEY) }, checked(*keys.toTypedArray()))
    }

    /** Hex without 0x, Bitcoin's WIF (both kinds), xprv, Solana's secret key and its key file. */
    @Test fun privateKeysAreRefused() {
        val hex = "0c28fca386c7a227600b2fe50b7cae11ec86d3bf1fbe471be89827e19d72aa1d"
        assertEquals(
            List(7) { refused(Refusal.PRIVATE_KEY) },
            checked(
                hex,
                hex.uppercase(),
                "5HueCGU8rMjxEXxiPuD5BDku4MkFqeZyd4dZ1jvhTVqvbTLvyTJ",
                "KwdMAjGmerYanjeui5SHS7JkmpZvVipYvB2LJGU1ZxJwYvP98617",
                "xprv9s21ZrQH143K3QTDL4LXw2F7HEK3wJUD2nW2nRk4stbPy6cq3jPPqjiChkVvvNKmPGJxWUtg6" +
                    "LnF5kejMRNNU3TGtRBeJgk33yuGBxrMPHi",
                "2Ana1pUpv2ZbMVkwF5FXapYeBEjdxDatLn7nvJkhgTSXbs59SyZSx866bXirPgj8QQVB57uxHJBG1YFvkRbFj4T",
                (1..64).joinToString(",", "[", "]"),
            ),
        )
    }

    /** Litecoin's and Dogecoin's WIF, the XRP Ledger's seeds, right or mistyped, and its secret numbers. */
    @Test fun theOtherNetworksPrivateKeysAreRefused() {
        val rows = listOf("554872", "394230", "209376", "323698", "140250", "387423", "652803", "258676")
        assertEquals(
            List(9) { refused(Refusal.PRIVATE_KEY) } + refused(Refusal.UNKNOWN),
            checked(
                "6u8Tnz8eXhYcnnJrHRX8uW98mQ8ayTC7NCsdDrofKyRVsj5xv2C",
                "T35wFyAkeVxYy4ynXVE1tjcuGy6UxAc36bQSskpxAk38SatWjNF1",
                "6J94cp45C3NYN1r9xzM9jjMCHM3fGn2MChbgqARXSBJWzVJvgRZ",
                "QNeay4gZVjU5Rkjxa87wZbv8o9UjvdixAeC6oabFL8UKNdKPVdsV",
                "sp5fghtJtpUorTwvof1NpDXAzNwf5",
                "sEdSKaCy2JT7JaM7v95H9SxkhP9wS2r",
                "sp5fghtJtpUorTwvof1NpDXAzNwf6",
                rows.joinToString(" "),
                rows.mapIndexed { index, row -> "${'A' + index}: $row" }.joinToString("\n"),
                rows.drop(1).joinToString(" "),
            ),
        )
    }

    /** Any text of the length an extended private key has, whichever network's. */
    @Test fun extendedPrivateKeysOfEveryNetworkAreRefused() {
        val key = "9s21ZrQH143K3QTDL4LXw2F7HEK3wJUD2nW2nRk4stbPy6cq3jPPqjiChkVvvNKmPGJxWUtg6" +
            "LnF5kejMRNNU3TGtRBeJgk33yuGBxrMPHi"
        val private = listOf("xprv", "yprv", "zprv", "tprv", "Ltpv", "Mtpv", "dgpv")
        val public = listOf("xpub", "ypub", "zpub", "tpub", "Ltub", "Mtub", "dgub")
        assertEquals(
            private.map { refused(Refusal.PRIVATE_KEY) } + public.map { refused(Refusal.CHECKSUM) },
            checked(*(private + public).map { it + key }.toTypedArray()),
        )
    }

    /** The public key of a whole account (AccountKeyTest). */
    @Test fun anExtendedPublicKeyIsFollowed() {
        val key = "xpub661MyMwAqRbcFtXgS5sYJABqqG9YLmC4Q1Rdap9gSE8NqtwybGhePY2gZ29ESFjqJoCu1Rupje8" +
            "YtGqsefD265TMg7usUDFdp6W1EGMcet8"
        assertEquals(listOf(valid(AddressKind.BITCOIN, key)), checked(" $key\n"))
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
