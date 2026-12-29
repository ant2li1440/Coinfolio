package com.coinfolio.portfolio

import android.app.Application
import com.coinfolio.portfolio.data.wallets.connect.WalletConnector
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The app is called Capitaro wherever people read its name. What an update and the kept data rest on still has the name
 * it was born with, Coinfolio: the package, the links wallets answer by and the site's address.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BrandNameTest {
    @Test fun thePhoneShowsTheNewNameAndKeepsTheOldPackage() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals("Capitaro", app.applicationInfo.loadLabel(app.packageManager).toString())
        assertEquals("com.coinfolio.portfolio", BuildConfig.APPLICATION_ID)
        assertEquals("coinfolio", WalletConnector.SCHEME)
    }

    @Test fun noTextSaysTheOldName() {
        val texts = File("src/main/res").listFiles().orEmpty().map { File(it, "strings.xml") }.filter(File::exists)
        assertEquals(LANGUAGES, texts.size)
        val cards = File("src/main/play").walk().filter { it.extension == "txt" }.toList()
        val site = File("../site").listFiles().orEmpty().filter { it.extension in listOf("html", "json") }
        assertTrue("$cards $site", cards.size >= LANGUAGES && site.size > 1)
        for (file in texts + cards + site) {
            val said = file.readText().replace(SITE, "").replace("com.coinfolio.portfolio", "")
            assertTrue("$file says the old name", !said.contains("Coinfolio", ignoreCase = true))
        }
        for (card in cards.filter { it.name == "title.txt" }) {
            assertTrue("$card", card.readText().startsWith("Capitaro"))
        }
    }

    private companion object {
        const val LANGUAGES = 14
        const val SITE = "ant2li1440.github.io/Coinfolio"
    }
}
