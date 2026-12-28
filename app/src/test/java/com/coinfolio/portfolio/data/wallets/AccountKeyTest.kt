package com.coinfolio.portfolio.data.wallets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The keys of Bitcoin and Litecoin accounts: how they are written, and the addresses worked out of them. The addresses
 * expected of BIP-84's and BIP-86's own keys are those the standards give; those of the other key, of the wallet with
 * the recovery words «all all all…» that Trezor tests with, were worked out by a separate program.
 */
class AccountKeyTest {
    private fun key(text: String) = requireNotNull(AccountKey.parse(text)) { text }

    private fun address(key: String, script: Script, change: Boolean, index: Int) =
        key(key).let { it.address(script, it.branch(change).child(index)) }

    @Test fun theAddressesAreThoseTheStandardsGive() {
        val segwit = "zpub6rFR7y4Q2AijBEqTUquhVz398htDFrtymD9xYYfG1m4wAcvPhXNfE3EfH1r1ADqtfSdVCToUG868RvUUkg" +
            "DKf31mGDtKsAYz2oz2AGutZYs"
        val taproot = "xpub6BgBgsespWvERF3LHQu6CnqdvfEvtMcQjYrcRzx53QJjSxarj2afYWcLteoGVky7D3UKDP9QyrLprQ3VCE" +
            "CoY49yfdDEHGCtMMj92pReUsQ"
        assertEquals(
            listOf(
                "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu",
                "bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g",
                "bc1q8c6fshw2dlwun7ekn9qwf37cu2rn755upcp6el",
                "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr",
                "bc1p3qkhfews2uk44qtvauqyr2ttdsw7svhkl9nkm9s9c3x4ax5h60wqwruhk7",
            ),
            listOf(
                address(segwit, Script.SEGWIT, change = false, index = 0),
                address(segwit, Script.SEGWIT, change = false, index = 1),
                address(segwit, Script.SEGWIT, change = true, index = 0),
                address(taproot, Script.TAPROOT, change = false, index = 0),
                address(taproot, Script.TAPROOT, change = true, index = 0),
            ),
        )
    }

    @Test fun eachScriptWritesTheAddressItsOwnWay() {
        val expected = mapOf(
            Script.LEGACY to listOf("1JAd7XCBzGudGpJQSDSfpmJhiygtLQWaGL", "16hgR6bjr99X6NhrsWuDR6NLpCLEacUNk"),
            Script.NESTED to listOf("3Nkv9BjSs79kMh2uYhaKBrvoK67E7Fg25R", "3AsRJiVEz9qTLpkAyHCd5nXMy5v6Ke8M8U"),
            Script.SEGWIT to
                listOf("bc1qh3xqdu88mg5txlhz9lyuj03tk77c7vzuzhmf7h", "bc1qqy2qnyadr4llqqym085alp2vwst657u9zpyvf5"),
            Script.TAPROOT to listOf(
                "bc1pjs4uualeal3qxl7feg7krrx09h05ukdw5k344eh9qfg0dkwms2vsffz534",
                "bc1plfx5ryfwdx54syrjf3kg3z2ahn6qa0nn486rt3w4trw3eh658zaspvpw5k",
            ),
        )
        assertEquals(expected, key(XPUB).scripts.associateWith { firstAndChange(XPUB, it) })
        val litecoin = mapOf(
            Script.LEGACY to listOf("LcPaNjW24w9gXczZcMRy6nNTwC4ASnvQSg", "LKKewdQRpWPCmu4s31WCVSA8Z2ZcJs1nsZ"),
            Script.NESTED to listOf("MUy4T59QpE1BACJoeaZf1WBCdnhg9rMySN", "MH5ZcbuCwGgt9L255ABxuRmmHnWYLiBUjZ"),
            Script.SEGWIT to
                listOf("ltc1qh3xqdu88mg5txlhz9lyuj03tk77c7vzuxtpdx8", "ltc1qqy2qnyadr4llqqym085alp2vwst657u9xa7g3y"),
        )
        assertEquals(litecoin, key(LTUB).scripts.associateWith { firstAndChange(LTUB, it) })
    }

    private fun firstAndChange(key: String, script: Script) =
        listOf(address(key, script, change = false, index = 0), address(key, script, change = true, index = 7))

    /** By whichever wallet it was written, a key is kept one way: what stands around it tells more than its letters. */
    @Test fun aKeyIsKeptOneWayHoweverItIsWritten() {
        val origin = "[5c9e228d/84'/0'/0']"
        val expected = mapOf(
            XPUB to XPUB,
            YPUB to YPUB,
            ZPUB to ZPUB,
            "pkh($XPUB)" to "pkh($XPUB)",
            "sh(wpkh($XPUB))" to YPUB,
            "wpkh($XPUB)" to ZPUB,
            "wpkh($origin$XPUB/<0;1>/*)#q8yexnzl" to ZPUB,
            "wpkh([5C9E228D/84h/0h/0h]$XPUB/0/*)" to ZPUB,
            "$origin$XPUB" to ZPUB,
            "[5c9e228d/49'/0'/0']$XPUB" to YPUB,
            "[5c9e228d/44'/0'/3']$XPUB" to "pkh($XPUB)",
            "[5c9e228d/86'/0'/0']$XPUB" to "tr($XPUB)",
            "[5c9e228d]$XPUB" to XPUB,
            "tr($XPUB/<0;1>/*)" to "tr($XPUB)",
            "[5c9e228d/84'/2'/0']$ZPUB" to "wpkh($LTUB)",
            LTUB to LTUB,
            MTUB to MTUB,
            "wpkh($LTUB)" to "wpkh($LTUB)",
        )
        assertEquals(expected, expected.mapValues { (written, _) -> (check(written) as? AddressCheck.Valid)?.text })
        val litecoins = expected.filterValues { "tub" in it }.keys
        for ((written, kept) in expected) {
            val kind = if (written in litecoins) AddressKind.LITECOIN else AddressKind.BITCOIN
            assertEquals(written, AddressCheck.Valid(kind, kept), check(written))
            assertEquals("Read again as itself", AddressCheck.Valid(kind, kept), check(kept))
        }
    }

    /** Some wallets write a Litecoin account as «zpub» too: only its owner can tell. */
    @Test fun aKeyIsOfTheNetworkItsOwnerSays() {
        val valid = AddressCheck.Valid(AddressKind.LITECOIN, "wpkh($LTUB)")
        assertEquals(valid, WalletAddresses.check(ZPUB, AddressKind.LITECOIN))
        assertEquals(AddressCheck.Valid(AddressKind.BITCOIN, ZPUB), WalletAddresses.check(ZPUB, AddressKind.EVM))
    }

    /** Test networks, Dogecoin, several owners, another coin's path, taproot on Litecoin, a wrong letter, no key. */
    @Test fun aKeyThatIsNotFollowedIsRefused() {
        val body = "C68QSdwrwMrEaacjiFDbdEMjkbr1qQ8P9VPt4D3AR1STFeLGZ9Mzwr8o7MtMx7XRHw2RzDmMqYbFg3mperJijA" +
            "t2dREY3oNgkpnp5U1fiu"
        val expected = mapOf(
            "tpubD$body" to Refusal.TEST_NETWORK,
            "upub5DDhyCoWhcmxQtpQnSuFmScUtj4rCava6BLSBKUEgV7uYfXwSMoazKCtVTQLqjCXQU3hZyvDSketudiUGh" +
                "m2SafnN1af6nggHd3StHu2bUi" to Refusal.TEST_NETWORK,
            "vpub5Y3yGsURrJKSGC1XcogsyXhz4hDJ9Cv51HrexiN84VVnbmMAh1y9cNs2WfMvqdrSp7AWKTWmuR1SnvL2zQ" +
                "B3EpMPEMH5ghWAZM76GpKx9P1" to Refusal.TEST_NETWORK,
            "dgub8rEKTxrrgkmp92G8ap55poBueveh623asy6d6pA88j3HGAP68zpdXZFzv9n6DRZkd7v1GJQCRjvVaDsBzX" +
                "eoq7a8zj5SNnvFTPWzmbLLc2B" to Refusal.EXTENDED_KEY,
            "Ypub6hSrK7DcsJWFEekG4YWjRsLJJPguBRaA4u4zEAKKaHTqPFMmDPr7ZghNNzCAPo37GVauSUJaAcTbZwnVSi" +
                "a2n1WrfqUkqqRdGFZu2XPdvL2" to Refusal.EXTENDED_KEY,
            "Zpub72H7cmtY1z3j5wwNtuJMdxRoUMqM83Zez1bD1ZDCxHqiSMAzU41gBkMWQC9kPhh2g8hiBwu8dGp9TEQ4AQ" +
                "z3aFCTYBBBRkF7XydYR99CPPU" to Refusal.EXTENDED_KEY,
            "[5c9e228d/44'/60'/0']$XPUB" to Refusal.EXTENDED_KEY,
            "tr($LTUB)" to Refusal.EXTENDED_KEY,
            XPUB.dropLast(1) + "z" to Refusal.CHECKSUM,
            // The right checksum, but of a number that is no point of the curve.
            "xpub6BiVtCpG9fQPxnPmHXG8PhtzQdWC2Su4qWu6XW9tpWFYhxydCLJGrWBJZ1pEgy3RCGPcAsyMG1SMmrvwxj" +
                "8zkaDwojHv4gbtzG9nd7dugC5" to Refusal.EXTENDED_KEY,
            // Recovery of the coins of several owners is not an account of one key.
            "wsh(sortedmulti(2,$XPUB,$YPUB))" to Refusal.UNKNOWN,
        )
        assertEquals(
            expected.mapValues { (_, refusal) -> AddressCheck.Refused(refusal) },
            expected.mapValues { (written, _) -> check(written) },
        )
    }

    /** The account's private key owns its coins, within a descriptor as well as alone. */
    @Test fun theAccountsPrivateKeyIsRefusedWhereverItStands() {
        val private = "xprv9xj9UhHNKHr6kJKJBVj82ZxFrbfhczBDUHyVj7kHGAiZqAeUenz2JhrphknUMAJ1b2wSFkjxzingBFqaqr" +
            "r6xATTQkDPjMHyHdtm1sHJNMg"
        listOf(private, "wpkh($private)", "wpkh([5c9e228d/84h/0h/0h]$private/<0;1>/*)#q8yexnzl").forEach {
            assertEquals(it, AddressCheck.Refused(Refusal.PRIVATE_KEY), check(it))
        }
    }

    @Test fun oneAccountIsToldHoweverItsKeyIsWritten() {
        assertTrue(AccountKey.same(XPUB, ZPUB))
        assertTrue(AccountKey.same("tr($XPUB)", YPUB))
        assertFalse("Another network's", AccountKey.same(XPUB, LTUB))
        assertFalse(AccountKey.same(XPUB, "1JAd7XCBzGudGpJQSDSfpmJhiygtLQWaGL"))
        assertThrows(IllegalArgumentException::class.java) { key(XPUB).branch(false).child(-1) }
    }

    private fun check(text: String) = WalletAddresses.check(text)

    private companion object {
        const val XPUB = "xpub6BiVtCpG9fQPxnPmHXG8PhtzQdWC2Su4qWu6XW9tpWFYhxydCLJGrWBJZ5H6qTAHdPQ7pQhtpjiYZVZARo" +
            "14qHiay2fvrX996oEP42u8wZy"
        const val YPUB = "ypub6WYmBsVBJLwsp5at7t3kbnzVabedy4tZkdRKJu3nCWdRm4nrSzTqUZqSaHEgqMpD32WvZtJTHQ56SnAj9V" +
            "R5dXQBqNNMSRxdNXJ2SdMZnge"
        const val ZPUB = "zpub6qP2VYA6T2VMfNmzxEqNot5zkZo5ugt4fjwY6HwfaX1JpAc5hedQ6dVabVCGqGU8SfdjKMu1k4ReL4nHsB" +
            "q6Rm5nhi4n2Ln7eFMfqCPKRUw"
        const val LTUB = "Ltub2Y9cLr2J36iQD9fht1G8Fa1DVRpknERCxo75Mau1C16FSLcRrLo1g9fjuwo8VrZYDbohQY6SfmMvfavHLh" +
            "6WgDW1GAZPXCuBbHzixYQsfog"
        const val MTUB = "Mtub2ryseWhDBnFt4SrpiN3kTf6ifPyCirQhsudJ8ynta1U8VSRf6zxaJDKsw9kiVmDTdEvWA1h18RiUYsXr4P" +
            "WXUTBc8WFp77ifs24NM5WHCj9"
    }
}
