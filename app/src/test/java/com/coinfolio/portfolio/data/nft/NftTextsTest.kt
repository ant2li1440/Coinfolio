package com.coinfolio.portfolio.data.nft

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Strangers' texts, made fit to be shown. */
class NftTextsTest {
    @Test fun aNameIsOneLineOfWhatIsSeen() {
        assertEquals("Azuki #1", NftTexts.name("  Azuki\r\n\t#1 "))
        assertEquals("moc.live", NftTexts.name("\u202Emoc.live\u202C\u0000\uFEFF"))
        assertEquals("", NftTexts.name(null))
        assertEquals("👩‍🚀 crew", NftTexts.name("👩‍🚀 crew"))
    }

    @Test fun aLongNameIsCutBetweenCharacters() {
        assertEquals("a".repeat(100), NftTexts.name("a".repeat(100)))
        assertEquals("a".repeat(100) + "…", NftTexts.name("a".repeat(101)))
        assertEquals("a".repeat(99) + "…", NftTexts.name("a".repeat(99) + "🚀🚀"))
    }

    @Test fun aDescriptionKeepsItsLines() {
        assertEquals("One\n\nTwo two", NftTexts.text("One \r\n\r\n\r\n\r\n  Two \t two\n"))
        assertEquals(1_001, NftTexts.text("b".repeat(5_000_000)).length)
    }

    @Test fun aPictureTooLongToBeKeptIsNone() {
        assertEquals("ipfs://Qm", NftTexts.picture(" ipfs://Qm\n"))
        assertNull(NftTexts.picture(" "))
        assertNull(NftTexts.picture(null))
        assertNull(NftTexts.picture("https://a.example/" + "a".repeat(2_000)))
        assertEquals(300_000, NftTexts.picture("data:image/png;base64,".padEnd(300_000, 'A'))?.length)
        assertNull(NftTexts.picture("data:image/png;base64,".padEnd(400_000, 'A')))
    }
}
