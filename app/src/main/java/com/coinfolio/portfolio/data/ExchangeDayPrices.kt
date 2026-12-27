package com.coinfolio.portfolio.data

import android.content.Context
import android.util.AtomicFile
import androidx.annotation.VisibleForTesting
import com.coinfolio.portfolio.data.imports.DayPrices
import com.coinfolio.portfolio.data.imports.ImportPrices
import com.coinfolio.portfolio.data.imports.Leg
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The prices of past days found for the records of exchanges ([DayPriceBook]), kept in one file on this phone beside
 * the exchanges' histories. They are what anyone can look up, not the user's: the file is no part of a portfolio's
 * records, of the cloud or of a backup, and stays when an exchange is disconnected. One that is missing or damaged
 * reads as an empty book, and the prices are found again.
 */
object ExchangeDayPrices {
    /** Looks prices up: the app's sources of past prices, or a test's. */
    fun interface Finder {
        @Throws(IOException::class)
        suspend fun find(needed: Set<Pair<Leg, String>>): DayPrices
    }

    /** Held while the book is read, changed and written back. */
    private val lock = Any()

    /** The time now, in milliseconds; the tests set it. */
    @VisibleForTesting internal var clock: () -> Long = System::currentTimeMillis

    private fun file(c: Context) =
        AtomicFile(File(File(c.applicationContext.filesDir, "exchange-history").apply { mkdirs() }, FILE))

    /** The prices found so far. */
    @JvmStatic fun book(c: Context): DayPriceBook = synchronized(lock) { read(c) }

    /**
     * Looks up those of [needed] that are worth asking for now ([DayPriceBook.wanted]) and keeps what was found, and
     * that the rest were asked for. True when a price was found that the book did not have, which is a change of
     * what the exchanges add to portfolios ([ExchangeChanges]). A source that cannot be
     * reached keeps nothing, so that the prices are asked for again the next time; and so does a caller cancelled
     * meanwhile, whose asking stops.
     */
    suspend fun find(c: Context, needed: Set<Pair<Leg, String>>, finder: Finder = live): Boolean {
        val wanted = book(c).wanted(needed, clock())
        val found = if (wanted.isEmpty()) null else asked(finder, wanted)
        // An asking that was interrupted may have come back short: what it lacks was not looked for.
        currentCoroutineContext().ensureActive()
        return (found != null && keep(c, wanted, found)).also { if (it) ExchangeChanges.changed() }
    }

    /** What [finder] has of [wanted]; null when it cannot be reached. */
    private suspend fun asked(finder: Finder, wanted: Set<Pair<Leg, String>>): DayPrices? = try {
        finder.find(wanted)
    } catch (ignored: IOException) {
        null
    }

    /** Keeps what [found] has of [wanted], and that the rest were asked for; true when the book has more prices. */
    private fun keep(c: Context, wanted: Set<Pair<Leg, String>>, found: DayPrices): Boolean = synchronized(lock) {
        val before = read(c)
        val after = before.with(wanted, found, clock())
        write(c, after)
        after.prices.size > before.prices.size
    }

    /** The app's sources of past prices: those the import of a file uses. */
    internal val live = Finder { needed -> ImportPrices.live().find(needed) }

    private fun read(c: Context): DayPriceBook = try {
        val bytes = file(c).readFully()
        if (bytes.size > MAX_BYTES) DayPriceBook() else DayPriceBook.decode(String(bytes, Charsets.UTF_8))
    } catch (ignored: IOException) {
        DayPriceBook()
    }

    /** Keeps [book]; what was kept stays whole when writing fails, and the prices are asked for again later. */
    private fun write(c: Context, book: DayPriceBook) {
        val file = file(c)
        val stream = try {
            file.startWrite()
        } catch (ignored: IOException) {
            return
        }
        try {
            stream.write(book.encode().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (ignored: IOException) {
            file.failWrite(stream)
        }
    }

    /** The file's name: no exchange is called this (their ids are plain words). */
    private const val FILE = "day-prices.json"

    /** Some hundred thousand prices; a larger file is not one this store wrote. */
    private const val MAX_BYTES = 8 * 1024 * 1024
}
