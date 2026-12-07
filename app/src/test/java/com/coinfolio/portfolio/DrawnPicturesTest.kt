package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A picture drawn differently from the recorded one is kept with the test results, with where it differs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DrawnPicturesTest {
    private val name = "DrawnPicturesTest-${System.nanoTime()}"
    private val kept = File(DrawnPictures.folder, "$name.png")

    private fun picture(width: Int = WIDTH) =
        Bitmap.createBitmap(width, HEIGHT, Bitmap.Config.ARGB_8888).apply { eraseColor(COLOUR) }

    @After fun cleanUp() {
        kept.delete()
        DrawnPictures.diffOf(name).delete()
    }

    @Test fun theRecordedPictureIsNotKept() {
        assertNull(DrawnPictures.keepIfDifferent(name, picture(), picture()))
        assertFalse(kept.exists())
        assertFalse(DrawnPictures.diffOf(name).exists())
    }

    @Test fun aPictureDrawnDifferentlyIsKeptWithItsDifferenceInRed() {
        val drawn = picture().apply { setPixel(X, Y, BLACK) }
        val file = DrawnPictures.keepIfDifferent(name, picture(), drawn)
        assertEquals(kept.absoluteFile, file?.absoluteFile)
        assertTrue(
            "Kept with the test results: $file",
            kept.absolutePath.endsWith("app/build/test-results/testDebugUnitTest/pictures/$name.png"),
        )
        val back = BitmapFactory.decodeFile(kept.path)
        assertNotNull("The drawn picture is kept", back)
        assertEquals(BLACK, back.getPixel(X, Y))
        assertEquals(COLOUR, back.getPixel(0, 0))
        val diff = BitmapFactory.decodeFile(DrawnPictures.diffOf(name).path)
        assertNotNull("Where it differs is kept", diff)
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) {
            val pixel = diff.getPixel(x, y)
            if (x == X && y == Y) {
                assertEquals("The pixel that differs is red", DrawnPictures.RED, pixel)
            } else {
                assertNotEquals("$x,$y is the same and not red", DrawnPictures.RED, pixel)
                assertEquals("$x,$y is opaque", OPAQUE, pixel ushr ALPHA_SHIFT)
            }
        }
    }

    @Test fun aPictureOfAnotherSizeIsKeptWithoutADifference() {
        val file = DrawnPictures.keepIfDifferent(name, picture(), picture(width = WIDTH + 1))
        assertNotNull(file)
        assertEquals(WIDTH + 1, BitmapFactory.decodeFile(kept.path).width)
        assertFalse(DrawnPictures.diffOf(name).exists())
    }

    private companion object {
        const val WIDTH = 4
        const val HEIGHT = 3
        const val X = 2
        const val Y = 1
        const val COLOUR = 0xFF336699.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val OPAQUE = 0xFF
        const val ALPHA_SHIFT = 24
    }
}
