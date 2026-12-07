package com.coinfolio.portfolio

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * Keeps a picture a test drew when it is not the recorded one: with the test results, which CI keeps, so a
 * difference that shows up once and not again can still be looked at.
 */
internal object DrawnPictures {
    /** The test results of this run: Gradle runs the tests in the module's folder. */
    val folder = File("build/test-results/testDebugUnitTest/pictures")

    /**
     * When [drawn] is not [recorded], writes it as `<name>.png` and, if both are the same size, `<name>-diff.png`:
     * the recorded picture faded, with every pixel that differs in red. The drawn file, or null when nothing differs.
     */
    fun keepIfDifferent(name: String, recorded: Bitmap, drawn: Bitmap): File? {
        val sameSize = recorded.width == drawn.width && recorded.height == drawn.height
        val expected = if (sameSize) pixels(recorded) else null
        val actual = pixels(drawn)
        if (expected != null && expected.contentEquals(actual)) return null
        folder.mkdirs()
        val kept = File(folder, "$name.png")
        write(drawn, kept)
        if (expected != null) {
            val diff = IntArray(actual.size) { i -> if (expected[i] == actual[i]) faded(expected[i]) else RED }
            write(Bitmap.createBitmap(diff, drawn.width, drawn.height, Bitmap.Config.ARGB_8888), diffOf(name))
        }
        System.err.println("Drawn differently from the recorded picture: ${kept.absolutePath}")
        return kept
    }

    /** Where the difference of [name] is written. */
    fun diffOf(name: String) = File(folder, "$name-diff.png")

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun write(bitmap: Bitmap, file: File) =
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, FULL_QUALITY, it) }

    /** [pixel] three quarters of the way to white, opaque: what did not change stays recognisable. */
    private fun faded(pixel: Int): Int {
        val channels = intArrayOf(RED_SHIFT, GREEN_SHIFT, 0).map { shift ->
            ((pixel shr shift and BYTE) + WHITE_PARTS * BYTE) / (WHITE_PARTS + 1) shl shift
        }
        return OPAQUE or channels.reduce(Int::or)
    }

    const val RED = 0xFFFF0000.toInt()
    private const val OPAQUE = 0xFF000000.toInt()
    private const val BYTE = 0xFF
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val WHITE_PARTS = 3
    private const val FULL_QUALITY = 100
}
