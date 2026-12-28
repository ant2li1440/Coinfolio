package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * The app's pages with the system's type at 200%, the largest Android offers, in Russian and in English: every text
 * reads whole ([EveryPage]).
 */
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi", fontScale = LargeTypeTest.LARGEST_TYPE)
class LargeTypeTest : EveryPage() {
    @Test fun everyPageReadsWholeAtTheLargestType() {
        val wrong = faults(Language.RU) + faults(Language.EN)
        assertEquals("Texts cut or broken at the largest type", emptyList<String>(), wrong)
    }

    companion object {
        /** The largest type Android's settings offer: 200%. */
        const val LARGEST_TYPE = 2f
    }
}
