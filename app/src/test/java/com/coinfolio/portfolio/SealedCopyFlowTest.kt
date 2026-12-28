package com.coinfolio.portfolio

import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.coinfolio.portfolio.data.BackupJson
import com.coinfolio.portfolio.data.SealedBackup
import com.google.firebase.FirebaseApp
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * «Копия под паролем» in the app itself: the password is asked twice, the file holds nothing that can be read, and
 * «Импорт JSON» opens it once the password is typed. The folder's copies have one too, unless both fields are empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
class SealedCopyFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val folder = TemporaryFolder()

    private val fixture = ScreensVisualTest()
    private val app = RuntimeEnvironment.getApplication()
    private val controller by lazy { Robolectric.buildActivity(MainActivity::class.java).setup() }
    private val copies get() = fixture.activity.services.backupActions()
    private val backups get() = fixture.activity.account.backups

    @Before fun start() {
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        fixture.activity = controller.get()
        fixture.seed()
        fixture.set("backups", LocalBackups(app, "a"))
        idle()
    }

    @After fun stop() {
        fixture.activity.dialogs().dismissAll()
        compose.waitForIdleIfShown()
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The key is made, and files written and read, beside the main thread. */
    private fun await(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            idle()
            Thread.sleep(10)
        }
    }

    /** The form on screen, laid out. */
    private fun form(): Dialog = ShadowDialog.getLatestDialog().also {
        WindowFrames.drawAfterLayout(it.window!!)
        idle()
        compose.waitForIdleIfShown()
    }

    private fun Dialog.type(vararg texts: String) {
        val fields = UiFields.all(window!!.decorView)
        for ((at, text) in texts.withIndex()) fields[at].type(text)
        compose.waitForIdleIfShown()
        UiDialogs.positive(this).press()
        idle()
        compose.waitForIdleIfShown()
    }

    private fun Dialog.says(text: String): Boolean {
        compose.waitForIdleIfShown()
        return UiNodes.texts(window!!.decorView).any { text in it.value }
    }

    private fun started(): Intent? = shadowOf(fixture.activity).nextStartedActivityForResult?.intent

    /** «Копия под паролем», the password typed twice, and the copy written to a file. */
    private fun export(): File {
        copies.exportSealed()
        val form = form()
        form.type(PASSWORD, PASSWORD)
        await("the key") { !form.isShowing }
        val asked = started()!!
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.action)
        val name = asked.getStringExtra(Intent.EXTRA_TITLE)!!
        assertTrue(name, name.matches(Regex("coinfolio-protected-\\d{4}-\\d{2}-\\d{2}\\.json")))
        val file = File(folder.root, name)
        ShadowToast.reset()
        copies.writeExport(Uri.fromFile(file), BackupActions.SEALED)
        await("the copy") { ShadowToast.getTextOfLatestToast() != null }
        assertEquals("Копия под паролем сохранена", ShadowToast.getTextOfLatestToast())
        return file
    }

    @Test fun theCopyIsUnreadableAndOpensWithThePassword() {
        val file = export()
        val text = file.readText()
        assertFalse("bitcoin" in text)
        assertEquals(7, BackupJson.decode(SealedBackup.open(text, PASSWORD)).purchases.size)
        assertNull("The key is not kept once the copy is written", backups.key(LocalBackups.EXPORT))

        copies.readImport(Uri.fromFile(file), null)
        await("the question for the password") { ShadowDialog.getLatestDialog()?.isShowing == true }
        val ask = form()
        assertEquals("Копия под паролем", UiDialogs.title(ask))
        ask.type("another password")
        await("the refusal") { ask.says("Пароль не подходит, или файл изменён.") }
        assertTrue(ask.isShowing)
        ask.type(PASSWORD)
        await("the import question") { ShadowDialog.getLatestDialog() !== ask }
        assertFalse(ask.isShowing)
        compose.waitForIdleIfShown()
        val question = UiDialogs.message(ShadowDialog.getLatestDialog())!!
        assertTrue(question, question.startsWith("Покупок: 7. Комиссий и корректировок: 3."))
    }

    @Test fun aPasswordThatIsShortOrMistypedIsNotTaken() {
        copies.exportSealed()
        val form = form()
        form.type("short", "short")
        assertTrue(form.says("Пароль слишком короткий."))
        form.type(PASSWORD, "$PASSWORD!")
        assertTrue(form.says("Пароли не совпадают."))
        assertTrue(form.isShowing)
        assertNull(started())
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        assertEquals("In no screenshot", secure, form.window!!.attributes.flags and secure)
    }

    /** The phone lost the key while the file was being chosen: a file without a password must not come instead. */
    @Test fun withoutTheKeyNothingIsWritten() {
        val file = File(folder.root, "copy.json")
        ShadowToast.reset()
        copies.writeExport(Uri.fromFile(file), BackupActions.SEALED)
        idle()
        assertEquals(
            "Копия не записана: телефон не сохранил ключ пароля. Начните экспорт ещё раз.",
            ShadowToast.getTextOfLatestToast(),
        )
        assertFalse(file.exists())
    }

    @Test fun theFoldersCopiesHaveThePasswordChosenForThem() {
        folderWith(PASSWORD, PASSWORD)
        val key = backups.folderKey()!!
        val copy = """{"version":3,"purchases":[]}""".toByteArray()
        val written = LocalBackups.folderBytes(copy, key)
        assertFalse("purchases" in String(written))
        assertEquals(String(copy), SealedBackup.open(String(written), PASSWORD))
        assertArrayEquals(copy, LocalBackups.copyIn(written, key))
        assertEquals("Coinfolio-protected-${key.name}-1-a.json", LocalBackups.folderName(File("1-a.json"), key))
        // The phone's key store was emptied: the copies stop rather than go on without the password.
        val kept = app.getSharedPreferences("archive-settings-" + backups.account, 0)
        kept.edit().putString(LocalBackups.FOLDER, "sealed1:AAAA").commit()
        assertThrows(LocalBackups.KeyLost::class.java) { backups.folderKey() }
        // Chosen again without one: as before.
        folderWith()
        assertNull(backups.folderKey())
        assertArrayEquals(copy, LocalBackups.folderBytes(copy, null))
        assertEquals("Coinfolio-1-a.json", LocalBackups.folderName(File("1-a.json"), null))
    }

    /** «Выбрать папку для копий» with [typed] in the form's fields. */
    private fun folderWith(vararg typed: String) {
        copies.chooseFolder()
        val form = form()
        assertEquals("Копировать JSON в выбранную папку?", UiDialogs.title(form))
        form.type(*typed)
        await("the folder picker") { !form.isShowing }
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, started()!!.action)
    }

    private companion object {
        const val PASSWORD = "four random words"
    }
}
