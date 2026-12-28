package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.Base58
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phantom's links: what Phantom is asked, and what is read of its answers, sealed here by the library it uses. */
class PhantomLinkTest {
    private val keys = ConnectionKeys(ByteArray(32) { (3 + it * 7).toByte() })
    private val link = PhantomLink(keys)

    private fun answer(vararg told: Pair<String, String>) = link.answer(mapOf(*told)::get)

    private fun sealed(data: String, key: String = THEIRS, nonce: String = NONCE) =
        answer("phantom_encryption_public_key" to key, "nonce" to nonce, "data" to data)

    @Test fun phantomIsAskedToConnectAndForNothingElse() {
        val asked = link.request("https://example.com/app/", "coinfolio.test://phantom")
        assertEquals(
            "https://phantom.app/ul/v1/connect?app_url=https%3A%2F%2Fexample.com%2Fapp%2F" +
                "&dapp_encryption_public_key=DcCskRPRTix8toyKQ9VjXKaPNmiTZUY3f4J7pMPqWeK5" +
                "&redirect_link=coinfolio.test%3A%2F%2Fphantom&cluster=mainnet-beta",
            asked,
        )
        assertFalse(asked.contains("sign", ignoreCase = true))
    }

    @Test fun theAddressIsReadFromItsAnswer() {
        assertEquals(WalletAnswer.Shown(listOf("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v")), sealed(CONNECTED))
    }

    @Test fun aRefusalIsToldFromAFailure() {
        assertEquals(WalletAnswer.Refused, answer("errorCode" to "4001", "errorMessage" to "User rejected"))
        assertEquals(WalletAnswer.Failed("Phantom answered -32603"), answer("errorCode" to "-32603"))
    }

    @Test fun anAnswerThatCannotBeReadIsAFailure() {
        val answers = mapOf(
            "without an address" to sealed(NO_KEY),
            "not JSON" to sealed(TEXT),
            "changed" to sealed("3" + CONNECTED.drop(1)),
            "with another key" to sealed(CONNECTED, key = "DcCskRPRTix8toyKQ9VjXKaPNmiTZUY3f4J7pMPqWeK5"),
            "with a key of zeros" to sealed(CONNECTED, key = "1".repeat(32)),
            "with a key cut short" to sealed(CONNECTED, key = THEIRS.dropLast(4)),
            "with no key" to answer("nonce" to NONCE, "data" to CONNECTED),
            "with no nonce" to answer("phantom_encryption_public_key" to THEIRS, "data" to CONNECTED),
            "not Base58" to sealed("0OIl"),
            "too long" to sealed("2".repeat(100_000)),
            "empty" to answer(),
        )
        for ((which, answer) in answers) assertTrue("$which: $answer", answer is WalletAnswer.Failed)
    }

    /** Base58 of a long text takes long to read: an answer longer than any is not read at all. */
    @Test fun anAnswerLongerThanAnyIsNotRead() {
        val wallet = ConnectionKeys(ByteArray(32) { 5 })
        val nonce = ByteArray(24) { 6 }
        fun told(length: Int): WalletAnswer {
            val said = """{"public_key":"Abc","session":"${"s".repeat(length)}"}""".toByteArray()
            return answer(
                "phantom_encryption_public_key" to Base58.encode(wallet.public),
                "nonce" to Base58.encode(nonce),
                "data" to Base58.encode(NaclBox(wallet, keys.public).seal(said, nonce)),
            )
        }
        assertEquals(WalletAnswer.Shown(listOf("Abc")), told(1_000))
        assertTrue(told(4_000) is WalletAnswer.Failed)
    }

    private companion object {
        const val THEIRS = "DKVZzBfWTQDY2Zfp9Pj84GsUYt23mpR1h4ESyBE1TKyg"
        const val NONCE = "2ZPPGM1FRzksryLr6687z12bVkQCk888y"
        const val CONNECTED =
            "2BmBEdnqNScCZCJqbY1nRWEb6nb3SuTpWSc472hyV1nBWaMDeBMrX1KtjBKgruoeFG1kDTabKMYVXdXBaWdx2f53oak8z5vL" +
            "XfQWRj3XTQNDtT2LjUcaoV3jaZHicyMEF"
        const val NO_KEY = "gtSGkXnGqsrPgvmFgrvG8AgmW6VYQBsjfyhMBkrPbkW9CC"
        const val TEXT = "9S1Vdq1v2Cv7hjY9a2MD5AHyWQfcU"
    }
}
