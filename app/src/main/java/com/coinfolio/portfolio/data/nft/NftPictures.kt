package com.coinfolio.portfolio.data.nft

import android.graphics.Bitmap
import android.util.LruCache
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The pictures of the items, by what their makers wrote ([Nft.picture]): asked of [web] a few at a time, where
 * [PictureSources] says, and kept in [files] and in memory. Nothing is asked for but what a page shows.
 */
class NftPictures(
    private val web: PictureWeb,
    private val files: PictureFiles,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val failures = ConcurrentHashMap<String, Long>()
    private val turns = Semaphore(AT_ONCE)

    /** Counts [forgetAll]s: a picture asked for before one is not kept after it. */
    private var generation = 0

    /** Deletes the files kept for longer than the app promises, also of a page that is not opened any more. */
    fun dropOld() = files.dropOld()

    /** Whether [picture] says where to take a picture from: a place the app would ask, or the picture itself. */
    fun knows(picture: String): Boolean = PictureSources.known(picture)

    /** [picture] if it is in memory already. */
    fun cached(picture: String): Bitmap? = memory.get(picture)

    /** [picture]; null when it cannot be had, which is not tried again for a while. Cancelling stops the waiting. */
    suspend fun load(picture: String): Bitmap? = cached(picture) ?: turns.withPermit {
        cached(picture) ?: if (failedLately(picture)) null else runInterruptible(io) { find(picture) }
    }

    /** Forgets all of them: another account signs in on this phone. */
    @Synchronized fun forgetAll() {
        generation++
        memory.evictAll()
        failures.clear()
        files.clear()
    }

    private fun failedLately(picture: String): Boolean =
        failures[picture].let { it != null && clock() - it < REST_MILLIS }

    private fun find(picture: String): Bitmap? {
        val started = current()
        val found = when (val source = PictureSources.of(picture)) {
            is PictureSource.Written -> PictureDecoder.decode(source.bytes, PictureSources.SIDE)
            is PictureSource.Web -> ask(source.url, started)
            null -> null
        }
        keep(started) { if (found == null) failures[picture] = clock() else memory.put(picture, found) }
        return found
    }

    private fun ask(url: String, started: Int): Bitmap? {
        files.read(url)?.let { kept -> PictureDecoder.decode(kept, PictureSources.SIDE) }?.let { return it }
        return try {
            val bytes = web.get(url)
            PictureDecoder.decode(bytes, PictureSources.SIDE)?.also { keep(started) { files.write(url, bytes) } }
        } catch (ignored: IOException) {
            null
        }
    }

    @Synchronized private fun current(): Int = generation

    /** Does [put] unless all was forgotten after [started]. */
    @Synchronized private fun keep(started: Int, put: () -> Unit) {
        if (generation == started) put()
    }

    companion object {
        /** A picture that could not be had is not asked for again so soon. */
        const val REST_MILLIS = 10 * 60_000L
        private const val AT_ONCE = 4
        private const val MEMORY_BYTES = 24 * 1024 * 1024
    }
}
