package com.coinfolio.portfolio.data.nft

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/**
 * The pictures asked for lately, in [folder], a cache the phone may empty at any time and never backs up: at most
 * [mostBytes] of them, the oldest dropped first, and none kept for longer than [KEPT_MILLIS].
 */
class PictureFiles(
    private val folder: File,
    private val mostBytes: Long = MOST_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The picture kept for [url]; null when there is none. */
    fun read(url: String): ByteArray? {
        val file = file(url)
        val age = clock() - file.lastModified()
        return try {
            if (age in 0..KEPT_MILLIS) file.takeIf { it.isFile }?.readBytes() else null
        } catch (ignored: IOException) {
            null
        }
    }

    /** Keeps [bytes] for [url]; not being able to is no trouble. */
    fun write(url: String, bytes: ByteArray) {
        val part = File(folder, UUID.randomUUID().toString() + PART)
        try {
            folder.mkdirs()
            part.writeBytes(bytes)
            val file = file(url)
            if (part.renameTo(file)) file.setLastModified(clock())
            trim()
        } catch (ignored: IOException) {
            // The picture is shown all the same, and asked for again the next time.
        } finally {
            part.delete()
        }
    }

    /** Drops all of them. */
    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
    }

    private fun trim() {
        val files = folder.listFiles { file -> !file.name.endsWith(PART) }.orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= mostBytes) break
            total -= file.length()
            file.delete()
        }
    }

    /** The name says nothing of whose picture it is. */
    private fun file(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return File(folder, digest.joinToString("") { "%02x".format(it) })
    }

    companion object {
        const val MOST_BYTES = 40L * 1024 * 1024
        const val KEPT_MILLIS = 30L * 24 * 60 * 60 * 1000
        private const val PART = ".part"
    }
}
