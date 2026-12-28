package com.coinfolio.portfolio.data

import java.io.IOException
import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A copy under a password: what is in the file, what opens it and what does not. */
class SealedBackupTest {
    private val sealed = SealedBackup.seal(COPY, KEY)

    @Test fun theFileOpensWithItsPasswordAndSaysNothingWithoutIt() {
        assertEquals(COPY, SealedBackup.open(sealed, PASSWORD))
        assertEquals(COPY, SealedBackup.open(sealed, KEY))
        assertTrue(SealedBackup.isSealed(sealed))
        assertFalse(SealedBackup.isSealed(COPY))
        assertFalse(sealed, "bitcoin" in sealed || PASSWORD in sealed)
        for (other in listOf("", "Four random word", PASSWORD.lowercase(), "$PASSWORD ")) {
            assertThrows(other, SealedBackup.WrongPassword::class.java) { SealedBackup.open(sealed, other) }
        }
    }

    /**
     * A file another program made by the same description (Python's cryptography package): the format is not the app's
     * alone, and files made today open in every later version.
     */
    @Test fun aFileMadeByAnotherProgramOpens() {
        val file = """
            {
              "kind": "coinfolio-protected-backup",
              "version": 1,
              "kdf": "argon2id",
              "memoryKiB": 32768,
              "passes": 3,
              "lanes": 1,
              "salt": "AAECAwQFBgcICQoLDA0ODw==",
              "cipher": "AES-256-GCM",
              "nonce": "ZGVmZ2hpamtsbW5v",
              "data": "avvNdab8uYiC6VZZgKnfHM4ymS3/QppTxkgjRH8tBJywft/l7JQrGO/uCbjvKn0dzQ0/h9O1sc4kBjzTALnix6Y="
            }
        """.trimIndent()
        assertEquals("""{"version":3,"app":"Coinfolio","text":"Кофе"}""", SealedBackup.open(file, WORDS))
        val decomposed = Normalizer.normalize(WORDS, Normalizer.Form.NFD)
        assertNotEquals(WORDS, decomposed)
        assertTrue("Typed on another keyboard", SealedBackup.open(file, decomposed).startsWith("{"))
    }

    @Test fun everyFileHasItsOwnNonceAndEveryPasswordItsOwnSalt() {
        assertNotEquals(sealed, SealedBackup.seal(COPY, KEY))
        val same = SealedBackup.key(PASSWORD)
        assertNotEquals(KEY.name, same.name)
        assertThrows(SealedBackup.WrongPassword::class.java) { SealedBackup.open(sealed, same) }
    }

    /** What the file says of itself is bound to what is in it; a file that asks too much of the phone gets nothing. */
    @Test fun aChangedFileIsRefused() {
        val data = Regex("\"data\": \"(.)").find(sealed)!!.groupValues[1]
        val changed = sealed.replace("\"data\": \"$data", "\"data\": \"${if (data == "A") "B" else "A"}")
        assertThrows(SealedBackup.WrongPassword::class.java) { SealedBackup.open(changed, KEY) }
        assertThrows(SealedBackup.WrongPassword::class.java) {
            SealedBackup.open(sealed.replace("\"passes\": 3", "\"passes\": 4"), KEY)
        }
        for ((said, instead) in listOf(
            "\"version\": 1" to "\"version\": 2",
            "argon2id" to "none",
            "AES-256-GCM" to "none",
            "\"memoryKiB\": 32768" to "\"memoryKiB\": 2000000",
            "\"memoryKiB\": 32768" to "\"memoryKiB\": 8",
            "\"passes\": 3" to "\"passes\": 1000000",
            "\"lanes\": 1" to "\"lanes\": 0",
            "\"salt\": \"" to "\"salt\": \"A!",
            "\"nonce\"" to "\"none\"",
        )) {
            val refused = assertThrows(instead, IOException::class.java) {
                SealedBackup.open(sealed.replace(said, instead), PASSWORD)
            }
            assertFalse(instead, refused is SealedBackup.WrongPassword)
        }
    }

    @Test fun theKeyIsKeptAsAText() {
        val back = SealedBackup.Key.from(KEY.kept())!!
        assertEquals(COPY, SealedBackup.open(sealed, back))
        assertEquals(KEY.name, back.name)
        assertEquals(sealed.length, SealedBackup.seal(COPY, back).length)
        for (none in listOf("", "a:b:c:d:e", "AAAA:1:1", KEY.kept() + ":1")) {
            assertNull(none, SealedBackup.Key.from(none))
        }
    }

    private companion object {
        const val PASSWORD = "Four random words"
        const val WORDS = "правильный конь й 1980"
        const val COPY = """{"version":3,"purchases":[{"coin":"bitcoin","quantity":0.1}]}"""

        /** Made once: slow on purpose. */
        val KEY = SealedBackup.key(PASSWORD)
    }
}
