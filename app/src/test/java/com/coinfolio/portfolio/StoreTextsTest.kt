package com.coinfolio.portfolio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's page in Google Play (src/main/play): a full one in every language of the app, no longer than it takes. */
class StoreTextsTest {
    private val play = File("src/main/play")

    private fun languagesOf(folder: String): Set<String> =
        File(play, folder).listFiles().orEmpty().map { it.name }.toSet()

    @Test fun thereIsAPageAndNewsInEveryLanguageOfTheApp() {
        assertEquals(Language.entries.size, STORE.size)
        assertEquals(STORE, languagesOf("listings"))
        assertEquals(STORE, languagesOf("release-notes"))
        assertEquals("en-US", File(play, "default-language.txt").readText().trim())
    }

    /** Google Play's limits, in the units it counts in; and nothing it could not show is left in a text. */
    @Test fun everyTextFits() {
        for (language in STORE) {
            val parts = mapOf(
                "listings/$language/title.txt" to 30,
                "listings/$language/short-description.txt" to 80,
                "listings/$language/full-description.txt" to 4000,
                "release-notes/$language/default.txt" to 500,
            )
            for ((path, limit) in parts) {
                val text = File(play, path).readText().trim()
                assertTrue("$path is empty", text.isNotEmpty())
                assertTrue("$path: ${text.length} of $limit", text.length <= limit)
            }
        }
    }

    /** What the app is and is not is said in every language: the exchanges it reads, and no more than it reads. */
    @Test fun everyPageNamesTheExchangesTheAppReads() {
        for (language in STORE) {
            val text = File(play, "listings/$language/full-description.txt").readText()
            for (exchange in listOf("Binance", "OKX", "Bybit", "Coinbase", "Kraken")) {
                assertTrue("$language: $exchange", exchange in text)
            }
            assertEquals("$language leaves something out", 15, text.lines().count { it.startsWith("• ") })
        }
    }

    private companion object {
        val STORE = setOf(
            "en-US", "ru-RU", "es-ES", "de-DE", "fr-FR", "pt-BR", "ar", "iw-IL", "tr-TR", "zh-CN", "ja-JP", "ko-KR",
            "hi-IN", "uk",
        )
    }
}
