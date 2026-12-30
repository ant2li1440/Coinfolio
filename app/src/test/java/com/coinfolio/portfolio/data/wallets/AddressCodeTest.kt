package com.coinfolio.portfolio.data.wallets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The address in what wallets' QR codes say: alone, in a payment link of a network, or with its network before it. */
class AddressCodeTest {
    private fun says(address: String, vararg codes: String) =
        codes.forEach { assertEquals(it, address, AddressCode.address(it)) }

    @Test fun anAddressAloneIsAsItIs() {
        says(EVM, EVM, " $EVM\n")
        says(BITCOIN, BITCOIN)
        says("zpub6rFR7y4Q2", "zpub6rFR7y4Q2")
        says("UQAAbc-_", "UQAAbc-_")
    }

    @Test fun ofAPaymentLinkTheAddressIsTaken() {
        says(BITCOIN, "bitcoin:$BITCOIN", "BITCOIN:$BITCOIN?amount=0.01&label=Me", "bitcoin://$BITCOIN")
        says("ltc1qabc", "litecoin:ltc1qabc?amount=1")
        says("D7Y55", "dogecoin:D7Y55")
        says(EVM, "ethereum:$EVM", "ethereum:pay-$EVM@1", "ethereum:$EVM@137?value=1e18", "ethereum:$EVM#x")
        says(SOLANA, "solana:$SOLANA?amount=1&spl-token=EPj")
        says("UQAAbc", "ton://transfer/UQAAbc?amount=1", "ton:UQAAbc")
        says("addr1xyz", "web+cardano:addr1xyz?amount=5", "cardano:addr1xyz")
        says("TXyz", "tron:TXyz")
        says("rAbc", "xrpl:rAbc", "ripple:rAbc?dt=7", "xrp:rAbc")
    }

    /** The first address of such a link is the token's; the wallet's own is the one paid. */
    @Test fun ofAPaymentInATokenTheOnePaidIsTaken() {
        val token = "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48"
        says(EVM, "ethereum:$token/transfer?address=$EVM&uint256=1")
        says(EVM, "ethereum:$token@1/transfer?uint256=1&address=$EVM")
    }

    @Test fun ofAnAddressOnANetworkTheAddressIsTaken() {
        says(EVM, "eip155:1:$EVM", "eip155:8453:$EVM")
        says(SOLANA, "solana:5eykt4UsFv8P8NJdTREpY1vzqKqZKvdp:$SOLANA")
    }

    @Test fun linksToSitesAreToldFromAddresses() {
        listOf("wc:abc@2?relay-protocol=irn&symKey=1", "tc://?v=2", "https://any.test/x", " HTTP://any.test")
            .forEach { assertTrue(it, AddressCode.isLink(it)) }
        listOf(EVM, "bitcoin:$BITCOIN", "").forEach { assertFalse(it, AddressCode.isLink(it)) }
    }

    /** What is no link known here is left for the check of addresses to refuse. */
    @Test fun anythingElseIsLeftAsItIs() {
        says("one two three", "one two three")
        says("mailto:a@b.c", "mailto:a@b.c")
        says("", "", "bitcoin:")
    }

    private companion object {
        const val EVM = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        const val BITCOIN = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
        const val SOLANA = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    }
}
