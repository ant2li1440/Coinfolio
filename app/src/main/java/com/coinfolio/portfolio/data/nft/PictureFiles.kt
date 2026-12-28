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
        return try {
            if (file.isFile && !old(file)) file.readBytes() else null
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

    /** Drops those kept for longer than [KEPT_MILLIS]. */
    fun dropOld() {
        folder.listFiles { file -> !file.name.endsWith(PART) && old(file) }?.forEach { it.delete() }
    }

    /** Whether [file] was kept for too long; one from a day to come, by a clock since set back, was too. */
    private fun old(file: File): Boolean = clock() - file.lastModified() !in 0..KEPT_MILLIS

    private fun trim() {
        dropOld()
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
