package com.coinfolio.portfolio.data.wallets.connect

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The sealed messages of the wallets' links, held against what TweetNaCl, the library wallets use, makes of them. */
class NaclBoxTest {
    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private val mine = ConnectionKeys(bytes(MINE))
    private val theirs = ConnectionKeys(bytes(THEIRS))
    private val nonce = bytes(NONCE)

    @Test fun aMessageIsSealedAndOpenedAsTheLibraryDoes() {
        assertEquals(MINE_PUBLIC, hex(mine.public))
        assertEquals(THEIRS_PUBLIC, hex(theirs.public))
        val text = "Публичный адрес и ничего больше. ".repeat(5).toByteArray()
        assertEquals(SEALED, hex(NaclBox(mine, theirs.public).seal(text, nonce)))
        assertArrayEquals("Opened by the other side", text, NaclBox(theirs, mine.public).open(bytes(SEALED), nonce))
        assertEquals("Of nothing", EMPTY, hex(NaclBox(mine, theirs.public).seal(ByteArray(0), nonce)))
        assertArrayEquals(ByteArray(0), NaclBox(theirs, mine.public).open(bytes(EMPTY), nonce))
    }

    @Test fun aMessageChangedCutOrOfAnotherIsNotOpened() {
        val box = NaclBox(theirs, mine.public)
        val sealed = bytes(SEALED)
        for (place in listOf(0, 15, 16, sealed.size - 1)) {
            val changed = sealed.clone().also { it[place] = (it[place] + 1).toByte() }
            assertNull("Changed at $place", box.open(changed, nonce))
        }
        assertNull("Cut", box.open(sealed.copyOf(sealed.size - 1), nonce))
        assertNull("Shorter than its seal", box.open(ByteArray(15), nonce))
        assertNull("With another nonce", box.open(sealed, NaclBox.nonce()))
        assertNull("With a nonce that is none", box.open(sealed, ByteArray(23)))
        assertNull("Sealed by someone else", NaclBox(theirs, ConnectionKeys.fresh().public).open(sealed, nonce))
    }

    @Test fun eachConnectionHasKeysOfItsOwn() {
        assertFalse(ConnectionKeys.fresh().public.contentEquals(ConnectionKeys.fresh().public))
        assertFalse(NaclBox.nonce().contentEquals(NaclBox.nonce()))
        assertArrayEquals("Kept and made again", mine.public, ConnectionKeys(mine.secret()).public)
    }

    private companion object {
        const val MINE = "030a11181f262d343b424950575e656c737a81888f969da4abb2b9c0c7ced5dc"
        const val MINE_PUBLIC = "bb50ff9e82a574cfbf820e97f60fb9c143ec7415cf514f8cfd98eff59e059614"
        const val THEIRS = "5a61686f767d848b9299a0a7aeb5bcc3cad1d8dfe6edf4fb020910171e252c33"
        const val THEIRS_PUBLIC = "b709001cacee90feada1ae3d7f491db6e06dc0f02c37cf76319a6dfdcfa6bc0f"
        const val NONCE = "11181f262d343b424950575e656c737a81888f969da4abb2"
        const val SEALED =
            "8ab9b64c8e91df53bc4af39e1c3c1efc39b16edef6b913983da7ee46ce59b1538ce5803db7cd3cc09077c19926b3bac5" +
            "1153a72624643494d0ab80e8ff89378fcaa74c02323c591445ec2d3eaf8555717ab7ee559b15263f67e6892c11a4d905" +
            "f3d3f9e81091ad5d02de30e2ea5bb343f42dee3754af58f61d90b09f6c9a3f51073eb52682b4ecbb49ef54e14c7756c3" +
            "a1a71b0e669a172836eb3733fc26b178e2b848e9f8b4fcc8d7700e1dce9e1b4d1aaacc42f34e55d4643995bb25f586ac" +
            "6f31bb25710be7aceb8143fe044b3aedbb16a35aef84320c58a17a1a6784bcb63f49704c39f1e069c42d7e8f55879417" +
            "2c9012587feeb019d90896eb7d88e55c345d6afdd6b52cff504ee5a2462feb4d12e9ad9ca920f494f8b4f9029809d3be" +
            "4fb455af1ccfed294cc87230d274c0a0e8dc351d063e645a9b2c6887"
        const val EMPTY = "da12b747355606f8c4852583fd9d409d"
    }
}
