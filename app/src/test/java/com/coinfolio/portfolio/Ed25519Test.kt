package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.Ed25519
import java.security.KeyPairGenerator
import java.security.Signature
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Ed25519 signatures as Coinbase's Ed25519 keys need them: the examples of RFC 8032 (section 7.1), and keys made by
 * Java's own Ed25519, whose signatures (the same for the same key and message) must come out byte for byte.
 */
class Ed25519Test {
    @Test fun theRfcExamplesComeOutExactly() {
        val examples = listOf(
            listOf(
                "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60",
                "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
                "",
                "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46b" +
                    "d25bf5f0595bbe24655141438e7a100b",
            ),
            listOf(
                "4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb",
                "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
                "72",
                "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c" +
                    "387b2eaeb4302aeeb00d291612bb0c00",
            ),
            listOf(
                "c5aa8df43f9f837bedb7442f31dcb7b166d38535076f094b85ce3a2e0b4458f7",
                "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025",
                "af82",
                "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac18ff9b538d16f290ae67f760984dc659" +
                    "4a7c15e9716ed28dc027beceea1ec40a",
            ),
        )
        for (example in examples) {
            val seed = bytes(example[0])
            assertEquals(example[1], hex(Ed25519.publicKey(seed)))
            assertEquals(example[3], hex(Ed25519.sign(seed, bytes(example[2]))))
        }
    }

    @Test fun keysMadeByJavaSignAsJavaSigns() {
        val random = Random(25519)
        repeat(KEYS) { n ->
            val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
            // Java puts the private part last in its PKCS#8 form, and the public key last in its X.509 form.
            val seed = keys.private.encoded.takeLast(SIZE).toByteArray()
            assertArrayEquals(keys.public.encoded.takeLast(SIZE).toByteArray(), Ed25519.publicKey(seed))
            val message = random.nextBytes(random.nextInt(0, LONGEST + 1) * (n % 2) + n)
            val java = Signature.getInstance("Ed25519")
            java.initSign(keys.private)
            java.update(message)
            val signature = Ed25519.sign(seed, message)
            assertArrayEquals("key $n", java.sign(), signature)
            val check = Signature.getInstance("Ed25519")
            check.initVerify(keys.public)
            check.update(message)
            assertEquals("key $n", true, check.verify(signature))
        }
    }

    private companion object {
        const val KEYS = 24
        const val SIZE = 32
        const val LONGEST = 300

        fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    }
}
