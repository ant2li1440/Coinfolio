package com.coinfolio.portfolio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The artworks and header pictures the app knows are the picture files it ships, each under its own name. The lists
 * are written out in LivingArt.kt (the release build drops the names a run-time lookup read, and the app then showed
 * no picture at all), so a picture added to res/drawable-nodpi and not to a list is caught here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ArtCatalogTest {
    /** The names of the picture files that start with [prefix], in name order. */
    private fun files(prefix: String): List<String> =
        (File(PICTURES).listFiles() ?: emptyArray()).map { it.nameWithoutExtension }
            .filter { it.startsWith(prefix) }.sorted()

    /** The name of the drawable [res] is. */
    private fun named(res: Int) = RuntimeEnvironment.getApplication().resources.getResourceEntryName(res)

    @Test fun everyArtworkFileIsKnownUnderItsName() {
        val known = LivingArt.all()
        assertEquals(files("art_"), known.map { it.name })
        known.forEach { assertEquals(it.name, named(it.res)) }
    }

    @Test fun everyArtworkIsOfAKnownKind() {
        LivingArt.all().forEach { art -> assertTrue(art.name, art.category in LivingArt.CATEGORIES) }
    }

    @Test fun everyHeaderPictureFileIsKnownUnderItsName() {
        val known = HeroArt.all()
        assertEquals(files("hero_"), known.map { it.name })
        known.forEach { assertEquals(it.name, named(it.res)) }
    }

    @Test fun fivePicturesForEachTheme() {
        assertEquals(PER_THEME, HeroArt.all().count { it.name.startsWith("hero_light_") })
        assertEquals(PER_THEME, HeroArt.all().count { it.name.startsWith("hero_dark_") })
    }

    private companion object {
        /** The picture files, from the module (tests run in app/). */
        const val PICTURES = "src/main/res/drawable-nodpi"
        const val PER_THEME = 5
    }
}
