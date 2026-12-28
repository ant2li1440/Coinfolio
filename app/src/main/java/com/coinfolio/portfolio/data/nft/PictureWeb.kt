package com.coinfolio.portfolio.data.nft

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** How the app asks for a picture; tests put their own in its place. */
fun interface PictureWeb {
    /** The picture at [url]. Blocks; an [IOException] for anything but a picture within the limits. */
    fun get(url: String): ByteArray
}

/**
 * Asks the two hosts of [PictureSources] and nobody else, wherever they would send it, and tells them nothing of the
 * phone. An answer over [MOST_BYTES] or slower than [WHOLE_MILLIS] is given up.
 */
internal object HttpPictureWeb : PictureWeb {
    /** The largest picture taken, in bytes. */
    const val MOST_BYTES = 2 * 1024 * 1024
    private const val WAIT_MILLIS = 15_000
    private const val WHOLE_MILLIS = 40_000L
    private const val BUFFER = 16 * 1024
    private const val NANOS = 1_000_000L
    private val HOSTS = setOf(PictureSources.PROXY, PictureSources.APTOS)

    override fun get(url: String): ByteArray {
        val asked = URL(url)
        if (asked.protocol != "https" || asked.host !in HOSTS) throw IOException("Not a host of pictures")
        val connection = asked.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = WAIT_MILLIS
            connection.readTimeout = WAIT_MILLIS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "image/webp,image/png,image/jpeg")
            connection.setRequestProperty("User-Agent", "Coinfolio")
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("HTTP $status from ${asked.host}")
            return connection.inputStream.use(::read)
        } finally {
            connection.disconnect()
        }
    }

    private fun read(input: InputStream): ByteArray {
        val end = System.nanoTime() + WHOLE_MILLIS * NANOS
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return out.toByteArray()
            if (out.size() + count > MOST_BYTES || System.nanoTime() > end) throw IOException("Too much of a picture")
            out.write(buffer, 0, count)
        }
    }
}
