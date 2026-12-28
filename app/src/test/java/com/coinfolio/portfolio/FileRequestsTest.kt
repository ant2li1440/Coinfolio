package com.coinfolio.portfolio

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A chosen file is written or read only for the account that asked, once its ledger is ready. What it says is said in
 * Russian, the app's own language, unless a test says otherwise (a test application starts in Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileRequestsTest {
    @Before fun russian() = AppLanguage.use(false)

    private val file: Uri = Uri.parse("content://documents/coinfolio.json")
    private val done = mutableListOf<String>()
    private val toasts = mutableListOf<String>()
    private var open: String? = "alice"
    private var signed: String? = "alice"
    private var hidden = false
    private var ready = true
    private var failed = false
    private var saved = true
    private var keptFlags = -1

    private val host = object : FileRequests.Host {
        override fun openUid() = open
        override fun signedInUid() = signed
        override fun alive() = true
        override fun ledgerOpen() = open != null
        override fun readFailed() = failed
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun exportReady() = saved
        override fun writeExport(uri: Uri, detail: String?) { done += "export ${detail.orEmpty()}$uri" }
        override fun readImport(uri: Uri) { done += "import $uri" }
        override fun writeExcel(uri: Uri) { done += "excel $uri" }
        override fun readTrades(uri: Uri) { done += "trades $uri" }
        override fun writeGains(uri: Uri, kind: Int, choice: String?) { done += "gains $kind $choice $uri" }
        override fun keepAccess(uri: Uri, flags: Int) { keptFlags = flags }
        override fun toast(message: String) { toasts += message }
    }
    private val files = FileRequests(RuntimeEnvironment.getApplication(), host)

    private fun chosen() = Intent().setData(file)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    @Test fun aChosenFileIsExportedForTheAccountThatAsked() {
        files.asked(FileRequests.EXPORT)
        assertTrue(files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen()))
        assertEquals(listOf("export $file"), done)
        assertEquals("Only the grant flags are kept", Intent.FLAG_GRANT_READ_URI_PERMISSION, keptFlags)
        assertNull(files.deferredFileUri)
        assertTrue(toasts.isEmpty())
    }

    /** Also after the app was closed while the file was chosen: a copy meant to have a password never comes without. */
    @Test fun aCopyUnderAPasswordIsStillOneWhenItsFileIsChosen() {
        files.asked(FileRequests.EXPORT, BackupActions.SEALED)
        val again = FileRequests(RuntimeEnvironment.getApplication(), host)
        again.restore(Bundle().also(files::save))
        again.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
        assertEquals(listOf("export sealed$file"), done)
    }

    @Test fun otherRequestsAndCancelledPickersAreNotFileRequests() {
        assertFalse(files.answered(12345, Activity.RESULT_OK, chosen()))
        files.asked(FileRequests.IMPORT)
        assertTrue(files.answered(FileRequests.IMPORT, Activity.RESULT_CANCELED, null))
        assertNull(files.fileRequestUid)
        assertTrue(done.isEmpty())
        assertTrue(toasts.isEmpty())
    }

    @Test fun aLostOrMismatchedRequestAsksToRepeat() {
        files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
        files.asked(FileRequests.IMPORT)
        files.answered(FileRequests.EXCEL, Activity.RESULT_OK, chosen())
        assertTrue(done.isEmpty())
        assertEquals(2, toasts.size)
        assertTrue(toasts.all { it.startsWith("Запрос файла не восстановлен") })
    }

    @Test fun theFileWaitsForTheLedgerAndThenRuns() {
        ready = false
        files.asked(FileRequests.EXCEL)
        files.answered(FileRequests.EXCEL, Activity.RESULT_OK, chosen())
        assertTrue(done.isEmpty())
        assertEquals(file, files.deferredFileUri)
        ready = true
        files.resume()
        assertEquals(listOf("excel $file"), done)
        files.resume()
        assertEquals("Runs once", 1, done.size)
    }

    @Test fun anotherSignedInAccountDropsTheFile() {
        ready = false
        files.asked(FileRequests.IMPORT)
        files.answered(FileRequests.IMPORT, Activity.RESULT_OK, chosen())
        signed = "bob"
        ready = true
        files.resume()
        assertTrue(done.isEmpty())
        assertNull(files.deferredFileUri)
        assertTrue(toasts.single().startsWith("Аккаунт изменился"))
    }

    @Test fun anImportWithHiddenAmountsOrAFailedReadIsDropped() {
        hidden = true
        files.asked(FileRequests.IMPORT)
        files.answered(FileRequests.IMPORT, Activity.RESULT_OK, chosen())
        hidden = false
        failed = true
        files.asked(FileRequests.EXPORT)
        files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
        assertTrue(done.isEmpty())
        assertTrue(toasts[0].startsWith("Сначала покажите суммы"))
        assertTrue(toasts[1].startsWith("Данные загружены с ошибкой"))
    }

    @Test fun aTradesFileIsReadOnceTheLedgerIsReady() {
        ready = false
        files.asked(FileRequests.TRADES)
        assertTrue(files.answered(FileRequests.TRADES, Activity.RESULT_OK, chosen()))
        assertTrue(done.isEmpty())
        ready = true
        files.resume()
        assertEquals(listOf("trades $file"), done)
        assertTrue(toasts.isEmpty())
    }

    @Test fun aTradesFileWithHiddenAmountsIsDropped() {
        hidden = true
        files.asked(FileRequests.TRADES)
        files.answered(FileRequests.TRADES, Activity.RESULT_OK, chosen())
        hidden = false
        files.resume()
        assertTrue(done.isEmpty())
        assertNull(files.deferredFileUri)
        assertTrue(toasts.single().startsWith("Сначала покажите суммы"))
    }

    @Test fun anExportAfterAFailedSaveIsNotWritten() {
        saved = false
        files.asked(FileRequests.EXPORT)
        files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
        assertTrue(done.isEmpty())
        assertEquals("Проверьте ошибку сохранения и повторите экспорт.", toasts.single())
    }

    @Test fun theAnswersAreInTheAppsLanguage() {
        saved = false
        AppLanguage.use(true)
        try {
            files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
            files.asked(FileRequests.EXPORT)
            files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
        } finally {
            AppLanguage.use(false)
        }
        assertEquals(
            listOf(
                "The file request was not restored. Repeat the import or export.",
                "Check the save error and repeat the export.",
            ),
            toasts,
        )
    }

    @Test fun theRequestAndTheChosenFileSurviveRecreation() {
        ready = false
        files.asked(FileRequests.EXPORT)
        files.answered(FileRequests.EXPORT, Activity.RESULT_OK, chosen())
        files.asked(FileRequests.IMPORT)
        val state = Bundle()
        files.save(state)
        val restored = FileRequests(RuntimeEnvironment.getApplication(), host)
        restored.restore(state)
        assertEquals("alice", restored.fileRequestUid)
        assertEquals(FileRequests.IMPORT, restored.fileRequestKind)
        assertEquals("alice", restored.deferredFileUid)
        assertEquals(FileRequests.EXPORT, restored.deferredFileKind)
        assertEquals(file, restored.deferredFileUri)
        ready = true
        restored.resume()
        assertEquals(listOf("export $file"), done)
    }

    @Test fun forgettingDropsBothTheRequestAndTheFile() {
        ready = false
        files.asked(FileRequests.GAINS_CSV, "2024:FIFO")
        files.answered(FileRequests.GAINS_CSV, Activity.RESULT_OK, chosen())
        files.asked(FileRequests.GAINS_XLSX, "2025:LIFO")
        files.forget()
        assertNull(files.fileRequestUid)
        assertEquals(0, files.fileRequestKind)
        assertNull(files.fileRequestDetail)
        assertNull(files.deferredFileUri)
        assertNull(files.deferredFileDetail)
        ready = true
        files.resume()
        assertTrue(done.isEmpty())
    }

    @Test fun aGainsReportIsWrittenAsItsKindForTheYearAndMethodAsked() {
        files.asked(FileRequests.GAINS_CSV, "2024:FIFO")
        assertTrue(files.answered(FileRequests.GAINS_CSV, Activity.RESULT_OK, chosen()))
        assertNull(files.fileRequestDetail)
        files.asked(FileRequests.GAINS_XLSX, "2025:LIFO")
        assertTrue(files.answered(FileRequests.GAINS_XLSX, Activity.RESULT_OK, chosen()))

        assertEquals(listOf("gains 17 2024:FIFO $file", "gains 18 2025:LIFO $file"), done)
        assertTrue(toasts.isEmpty())
    }

    @Test fun theGainsReportsYearAndMethodSurviveRecreation() {
        ready = false
        files.asked(FileRequests.GAINS_XLSX, "2024:AVERAGE")
        files.answered(FileRequests.GAINS_XLSX, Activity.RESULT_OK, chosen())
        files.asked(FileRequests.GAINS_CSV, "2023:LIFO")
        val state = Bundle()
        files.save(state)
        val restored = FileRequests(RuntimeEnvironment.getApplication(), host)
        restored.restore(state)

        ready = true
        restored.resume()
        restored.answered(FileRequests.GAINS_CSV, Activity.RESULT_OK, chosen())

        assertEquals(listOf("gains 18 2024:AVERAGE $file", "gains 17 2023:LIFO $file"), done)
    }
}
