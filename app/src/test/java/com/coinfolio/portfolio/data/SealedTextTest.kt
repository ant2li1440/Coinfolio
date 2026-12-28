package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.data.wallets.WalletBook
import java.security.KeyStoreException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A text kept encrypted on the phone; the key here is of the same kind as the phone's key store makes. */
class SealedTextTest {
    private class Memory(var text: String? = null) : WalletBook.Store {
        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private val key = newKey()

    @Test fun whatIsKeptSaysNothingAndComesBack() {
        val memory = Memory()
        val text = """{"address":"zpub6qP2VYA6T2VM","name":"Сейф"}"""
        SealedText(memory) { key }.write(text)
        val kept = memory.text.orEmpty()
        assertTrue(kept, kept.startsWith("sealed1:"))
        assertFalse(kept, "zpub" in kept)
        assertEquals(text, SealedText(memory) { key }.read())

        SealedText(memory) { key }.write(text)
        assertNotEquals("The same text is never written alike twice", kept, memory.text)
        assertNull(SealedText(Memory()) { key }.read())
    }

    /** A book kept before it was encrypted comes back whole, and is encrypted from then on. */
    @Test fun aTextKeptBeforeIsReadAndSealedAtOnce() {
        val before = """{"version":2,"addresses":[],"readings":{}}"""
        val memory = Memory(before)
        assertEquals(before, SealedText(memory) { key }.read())
        assertTrue(memory.text.orEmpty().startsWith("sealed1:"))
        assertEquals(before, SealedText(memory) { key }.read())
    }

    @Test fun aTextOfAnotherKeyOrDamagedIsNone() {
        val memory = Memory()
        SealedText(memory) { key }.write("text")
        assertNull(SealedText(memory) { newKey() }.read())
        memory.text = "sealed1:not Base64"
        assertNull(SealedText(memory) { key }.read())
        memory.text = "sealed1:AAAA"
        assertNull(SealedText(memory) { key }.read())
    }

    /** The key store of some phones fails now and then: once is tried again. */
    @Test fun aKeyStoreThatFailsOnceIsAskedAgain() {
        val memory = Memory()
        var calls = 0
        val flaky = SealedText(memory) { if (calls++ % 2 == 0) throw KeyStoreException("busy") else key }
        flaky.write("text")
        assertTrue(memory.text.orEmpty().startsWith("sealed1:"))
        assertEquals("text", flaky.read())
    }

    /** Without a key store the text is kept as it was before, and not lost. */
    @Test fun aPhoneWithoutAKeyStoreStillKeepsTheText() {
        val memory = Memory()
        val broken = SealedText(memory) { throw KeyStoreException("none") }
        broken.write("{}")
        assertEquals("{}" to "{}", memory.text to broken.read())
    }
}
