package com.coinfolio.portfolio

import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

/** The app's pages in its other languages, at the usual type: every text reads whole ([EveryPage]). */
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class LanguagePagesTest : EveryPage() {
    @Test fun everyPageReadsWholeInEachLanguage() {
        val asked = System.getenv("LANGUAGES")?.split(',')?.mapNotNull(Language::of)
        val wrong = (asked ?: listOf(Language.DE, Language.HE, Language.HI, Language.JA)).flatMap { faults(it) }
        assertEquals("Texts cut or broken", emptyList<String>(), wrong)
    }
}
