package com.coinfolio.portfolio.data.nft

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Makes pictures of strangers' bytes: of the plain kinds alone, by what they begin with, and of a sane size. */
internal object PictureDecoder {
    private const val MOST_SIDE = 4_096

    /** Where a WebP says what it is, after «RIFF» and its size. */
    private const val WEBP_AT = 8
    private val PNG = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
    private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

    /** [bytes] as a picture of about [side] pixels at most, the first one if it moves; null when it is none. */
    fun decode(bytes: ByteArray, side: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (plain(bytes)) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (minOf(bounds.outWidth, bounds.outHeight) <= 0 || longest > MOST_SIDE) return null
        val options = BitmapFactory.Options()
        options.inSampleSize = 1
        while (longest / options.inSampleSize > side) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Whether [bytes] begin as a PNG or a JPEG does, whatever they are said to be. */
    fun pngOrJpeg(bytes: ByteArray): Boolean = bytes.has(PNG, 0) || bytes.has(JPEG, 0)

    private fun plain(bytes: ByteArray): Boolean = pngOrJpeg(bytes) ||
        bytes.has("GIF8".toByteArray(), 0) || bytes.has("RIFF".toByteArray(), 0) &&
        bytes.has("WEBP".toByteArray(), WEBP_AT)

    private fun ByteArray.has(mark: ByteArray, at: Int): Boolean =
        size >= at + mark.size && mark.indices.all { this[at + it] == mark[it] }
}
