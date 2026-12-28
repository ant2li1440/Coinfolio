package com.coinfolio.portfolio

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.coinfolio.portfolio.data.BackupFiles
import com.coinfolio.portfolio.data.BackupJson
import com.coinfolio.portfolio.data.XlsxExport
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * JSON and Excel copies read and written through [BackupFiles], off the main thread. What a refusal says is said in
 * Russian, the app's own language (a test application starts in the language of Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BackupFilesTest {
    @Before fun russian() = AppLanguage.use(false)

    @get:Rule val folder = TemporaryFolder()

    private val files = BackupFiles(RuntimeEnvironment.getApplication().contentResolver, Dispatchers.Unconfined)
    private val assets = listOf(Portfolio.Asset("my-token", "MYT", "My Token", "◈"))

    private fun file(name: String, text: String? = null): Uri {
        val f = File(folder.root, name)
        if (text != null) f.writeText(text)
        return Uri.fromFile(f)
    }

    /** The golden ledger written to a file and read back: same records, same totals to the cent. */
    @Test fun jsonCopyReadsBackWithTheSameTotals() = runTest {
        val buys = GoldenLedgerTest.purchases()
        val ops = GoldenLedgerTest.operations()
        val uri = file("copy.json")
        files.writeJson(uri, BackupJson(buys, assets, ops), "2024-08-03T00:00:00Z")
        val written = File(uri.path!!).readText()
        // The same bytes the export always produced: indented JSON of BackupJson.encode.
        assertEquals(BackupJson(buys, assets, ops).encode("2024-08-03T00:00:00Z").toString(2), written)
        val back = files.readJson(uri)
        assertEquals(buys.size, back.purchases.size)
        assertEquals(ops.size, back.operations.size)
        assertEquals("MYT", back.assets[0].symbol)
        val before = PortfolioAnalytics.calculate(Portfolio.holdings(buys, ops), GoldenLedgerTest.prices(), emptyMap())
        val after = PortfolioAnalytics.calculate(Portfolio.holdings(back.purchases, back.operations),
            GoldenLedgerTest.prices(), emptyMap())
        assertEquals(before.totalValue!!, after.totalValue!!, 0.0)
        assertEquals(31050.00, after.totalProfit!!, 0.005)
    }

    @Test fun firstVersionFilesStillImport() = runTest {
        val v1 = "{\"version\":1,\"purchases\":[" +
            "{\"id\":\"a1\",\"coin\":\"bitcoin\",\"quantity\":0.5,\"price\":40000,\"date\":\"2024-01-10\"}]}"
        val back = files.readJson(file("v1.json", v1))
        assertEquals(20000.00, back.purchases.single().invested, 0.005)
    }

    @Test fun filesOverFiveMegabytesAreRefusedBeforeDecoding() = runTest {
        val uri = file("big.json", "{\"version\":3,\"purchases\":[],\"pad\":\"" + "x".repeat(BackupFiles.LIMIT) + "\"}")
        try {
            files.readJson(uri)
            fail("a file over the limit was read")
        } catch (e: IOException) {
            assertEquals("Файл больше 5 МБ", e.message)
        }
    }

    @Test fun theCheckRunsFirstAndCanRefuseTheFile() = runTest {
        var checked = false
        val uri = file("v1.json", "not even json")
        try {
            files.readJson(uri, check = {
                checked = true
                throw IOException("Файл повреждён.")
            })
            fail("the check did not refuse the file")
        } catch (e: IOException) {
            assertEquals("Файл повреждён.", e.message)
        }
        assertTrue(checked)
    }

    @Test fun activityVariantsReportOnTheMainThreadAndDropUnwantedWrites() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val uri = file("copy.json")
        val backup = BackupJson(GoldenLedgerTest.purchases(), assets, GoldenLedgerTest.operations())
        val results = mutableListOf<Exception?>()

        // The account changed while encoding: nothing is written and nobody is told.
        files.writeJsonIn(activity, uri, backup, "2024-08-03T00:00:00Z", { false }) { results += it }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(File(uri.path!!).exists())
        assertTrue(results.isEmpty())

        files.writeJsonIn(activity, uri, backup, "2024-08-03T00:00:00Z", { true }) { results += it }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<Exception?>(null), results)
        assertEquals(4, JSONObject(File(uri.path!!).readText()).getInt("version"))

        var read: BackupJson? = null
        var failure: Exception? = null
        files.readJsonIn(activity.lifecycleScope, uri, null) { b, e -> read = b; failure = e }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(failure)
        assertEquals(GoldenLedgerTest.purchases().size, read!!.purchases.size)

        files.readJsonIn(activity.lifecycleScope, file("broken.json", "{"), null) { b, e -> read = b; failure = e }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(read)
        assertTrue(failure is org.json.JSONException)
    }

    @Test fun workbookIsAZipFile() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val uri = file("book.xlsx")
        val rows = listOf(listOf<Any?>("2024-01-10", "Bitcoin"))
        val sheet = XlsxExport.Sheet("Покупки", listOf("Дата", "Монета"), rows)
        var error: Exception? = IOException("not called")
        files.writeXlsxIn(activity, uri, listOf(sheet)) { error = it }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(error)
        val bytes = File(uri.path!!).readBytes()
        assertEquals("PK", String(bytes, 0, 2, Charsets.US_ASCII))
    }
}
