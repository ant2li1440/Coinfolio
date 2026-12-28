package com.coinfolio.portfolio.data

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.UserTexts
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.function.BiConsumer
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A check run on the file before it is read; it throws to refuse the file. */
fun interface FileCheck {
    @Throws(IOException::class)
    fun run()
}

/**
 * The user's copies on disk: the JSON backup (same format and versions as [BackupJson]), the
 * Excel workbook and a text such as a CSV report. Reading and writing happen on [io]; the `*In`
 * variants run in an activity's scope, are cancelled with it, and report back on the main thread.
 */
@Suppress("TooManyFunctions") // each public one writes or reads one kind of copy, in a suspend form or an activity's
class BackupFiles(private val resolver: ContentResolver, private val io: CoroutineDispatcher = Dispatchers.IO) {

    /** Writes [backup] as indented UTF-8 JSON, under [key]'s password when given, replacing what [uri] held. */
    suspend fun writeJson(uri: Uri, backup: BackupJson, savedAt: String, key: SealedBackup.Key? = null) =
        writeText(uri, encoded(backup, savedAt, key))

    private suspend fun encoded(backup: BackupJson, savedAt: String, key: SealedBackup.Key?): String =
        withContext(io) {
            val text = backup.encode(savedAt).toString(2)
            if (key == null) text else SealedBackup.seal(text, key)
        }

    suspend fun writeXlsx(uri: Uri, sheets: List<XlsxExport.Sheet>) = withContext(io) {
        open(uri).use { XlsxExport.write(it, sheets) }
    }

    /**
     * Reads and decodes a backup of any supported version; [check] runs first when given. One under a password is
     * opened with [password]; without it, SealedBackup.PasswordNeeded says that one is needed.
     */
    suspend fun readJson(uri: Uri, check: FileCheck? = null, password: String? = null): BackupJson = withContext(io) {
        check?.run()
        val text = readText(uri, SealedBackup.LIMIT, R.string.backup_file_over_5mb)
        BackupJson.decode(
            if (SealedBackup.isSealed(text)) {
                SealedBackup.open(text, password ?: throw SealedBackup.PasswordNeeded())
            } else if (text.length > LIMIT) {
                throw IOException(UserTexts.get(R.string.backup_file_over_5mb))
            } else {
                text
            },
        )
    }

    /**
     * Encodes [backup] saved at [savedAt], under [key]'s password when given, then writes it only if [stillWanted]
     * (asked on the main thread, as the account may change meanwhile). [done] gets null after a write, the error
     * otherwise, and is not called when the write was dropped.
     */
    @JvmOverloads
    @Suppress("LongParameterList") // the copy is three of them: what it holds, when it was saved and its password's key
    fun writeJsonIn(owner: LifecycleOwner, uri: Uri, backup: BackupJson, savedAt: String,
                    stillWanted: BooleanSupplier, key: SealedBackup.Key? = null, done: Consumer<Exception?>): Job =
        owner.lifecycleScope.launch {
            val error = attempt {
                val text = encoded(backup, savedAt, key)
                if (!stillWanted.asBoolean) return@launch
                writeText(uri, text)
            }
            done.accept(error)
        }

    fun writeXlsxIn(owner: LifecycleOwner, uri: Uri, sheets: List<XlsxExport.Sheet>, done: Consumer<Exception?>): Job =
        owner.lifecycleScope.launch { done.accept(attempt { writeXlsx(uri, sheets) }) }

    /**
     * [done] gets the decoded backup, or null and the reason it could not be read, on [scope]'s thread; when
     * [scope] is cancelled first, it gets nothing. A backup under a password is opened with [password].
     */
    @JvmOverloads
    fun readJsonIn(scope: CoroutineScope, uri: Uri, check: FileCheck?, password: String? = null,
                   done: BiConsumer<BackupJson?, Exception?>): Job =
        scope.launch {
            var backup: BackupJson? = null
            val error = attempt { backup = readJson(uri, check, password) }
            done.accept(backup, error)
        }

    /** Writes [text] as UTF-8, replacing what [uri] held; [done] gets null after the write, the error otherwise. */
    fun writeTextIn(owner: LifecycleOwner, uri: Uri, text: String, done: Consumer<Exception?>): Job =
        owner.lifecycleScope.launch { done.accept(attempt { writeText(uri, text) }) }

    private suspend fun writeText(uri: Uri, text: String) = withContext(io) {
        open(uri).use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    private fun open(uri: Uri): OutputStream = resolver.openOutputStream(uri, "wt") ?: throw IOException()

    /**
     * The text of [uri], as UTF-8, read on [io]; past [limit] bytes it stops unread, with the text [tooLarge] as the
     * reason: a trades file is read with [TRADES_LIMIT].
     */
    suspend fun readText(uri: Uri, limit: Int, @StringRes tooLarge: Int): String = withContext(io) {
        val stream = resolver.openInputStream(uri) ?: throw IOException()
        stream.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = it.read(buffer)
                if (n == -1) break
                if (out.size() + n > limit) throw IOException(UserTexts.get(tooLarge))
                out.write(buffer, 0, n)
            }
            out.toString("UTF-8")
        }
    }

    /** Runs [block]; any failure but cancellation comes back as the result. */
    private inline fun attempt(block: () -> Unit): Exception? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e
    }

    companion object {
        /** Larger files are refused before they are decoded. */
        const val LIMIT = 5_000_000

        /** Larger trades files are refused before they are read into a table: as many characters as it takes. */
        const val TRADES_LIMIT = 10_000_000
    }
}
