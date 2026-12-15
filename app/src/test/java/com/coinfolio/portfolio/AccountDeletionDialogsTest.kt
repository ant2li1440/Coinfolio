package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.AccountDeletion
import com.coinfolio.portfolio.data.AccountGateway
import com.coinfolio.portfolio.data.CloudEraser
import com.coinfolio.portfolio.data.CloudTree
import com.coinfolio.portfolio.data.SignInAgainException
import java.io.IOException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** «Удалить аккаунт и все данные»: what is asked first, the word that confirms, and what each answer leads to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AccountDeletionDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val scope = MainScope()

    /** What was done, in order: the deletion's steps («erase», «delete user», «wipe») and the host's calls. */
    private val done = mutableListOf<String>()
    private var saving = false
    private var lastSignIn: Long? = NOW
    private var cloudFailure: Exception? = null
    private var userRefusal: Exception? = null

    private val gateway = object : AccountGateway {
        override fun uid() = "u"
        override fun lastSignIn() = lastSignIn
        override suspend fun deleteUser() {
            userRefusal?.let { throw it }
            done += "delete user"
        }
    }
    private val tree = object : CloudTree {
        override suspend fun ids(path: String): List<String> {
            cloudFailure?.let { throw it }
            return emptyList()
        }
        override suspend fun delete(paths: List<String>) {
            done += "erase"
        }
    }
    private val dialogs = AccountDeletionDialogs(activity, kit, object : AccountDeletionDialogs.Host {
        override fun question(): KitDialog.Builder = shower.question()
        override fun showForm(dialog: Dialog) = shower.showForm(dialog)
        override fun saving() = saving
        override fun email() = "me@example.invalid"
        override fun signOut() { done += "sign out" }
        override fun openBackups() { done += "backups" }
        override fun sessionScope() = scope
    }, AccountDeletion(gateway, CloudEraser(tree), { done += "wipe" }, { NOW }))

    @Before fun russian() = AppLanguage.use(false)

    @After fun close() {
        shower.dismissAll()
        scope.cancel()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
    }

    /** The dialog shown last, once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says in its form, line by line. */
    private fun said(dialog: Dialog): List<String> = UiNodes.texts(dialog.window!!.decorView).map { it.value }

    /** Types [word] in the form's field and presses «Удалить». */
    private fun confirm(form: Dialog, word: String) {
        UiFields.all(form.window!!.decorView).single().type(word)
        shown()
        assertTrue(UiDialogs.positive(form).press())
        shown()
    }

    @Test fun unsentChangesAreWaitedFor() {
        saving = true
        dialogs.start()
        val dialog = shown()

        assertEquals("Есть несохранённые изменения", UiDialogs.title(dialog))
        assertEquals("Дождитесь, пока изменения сохранятся, и повторите удаление.", UiDialogs.message(dialog))
        assertEquals(emptyList<String>(), done)
    }

    @Test fun anOldSignInAsksToSignInAgainAndDeletesNothing() {
        lastSignIn = NOW - 5 * 60 * 1000L
        dialogs.start()
        val dialog = shown()

        assertEquals("Войдите заново", UiDialogs.title(dialog))
        assertEquals(
            "Удалить аккаунт можно только сразу после входа. Выйдите, войдите снова и в течение 4 минут выберите " +
                "«Удалить аккаунт и все данные». Ничего не удалено.",
            UiDialogs.message(dialog),
        )
        assertEquals("Отмена", UiDialogs.negative(dialog).text)
        assertTrue(UiDialogs.positive(dialog).press())
        shown()
        assertEquals(listOf("sign out"), done)
    }

    @Test fun theFormSaysWhatGoesAndHowToKeepACopy() {
        dialogs.start()
        val form = shown()

        assertEquals("Удаление аккаунта", UiDialogs.title(form))
        val lines = said(form)
        assertTrue(lines.toString(), lines.contains(
            "Будут удалены навсегда: аккаунт me@example.invalid, все портфели и записи в облаке, а также всё, что " +
                "Coinfolio хранит на этом телефоне: ключи бирж, адреса, настройки, локальные копии. После удаления " +
                "приложение закроется.",
        ))
        assertTrue(lines.toString(), lines.contains(
            "Чтобы портфель остался у вас, сначала сохраните копию в файл: «Сохранить копию».",
        ))
        assertTrue(lines.toString(), lines.contains("Введите УДАЛИТЬ"))
        assertEquals("", UiFields.all(form.window!!.decorView).single().text)
        assertEquals(listOf("Отмена", "Удалить", "Сохранить копию"),
            listOf(UiDialogs.negative(form).text, UiDialogs.positive(form).text, UiDialogs.neutral(form).text))
    }

    @Test fun saveACopyOpensTheBackups() {
        dialogs.start()
        val form = shown()

        assertTrue(UiDialogs.neutral(form).press())
        shown()

        assertEquals(listOf("backups"), done)
        assertFalse(form.isShowing)
    }

    @Test fun anotherWordDeletesNothing() {
        dialogs.start()
        val form = shown()

        confirm(form, "удали")

        assertTrue(said(form).toString(), said(form).contains("Чтобы подтвердить удаление, введите УДАЛИТЬ."))
        assertTrue(form.isShowing)
        assertEquals(emptyList<String>(), done)
    }

    @Test fun theWordInAnyCaseDeletesEverything() {
        dialogs.start()
        val form = shown()

        confirm(form, "  удалить ")

        assertEquals(listOf("erase", "delete user", "wipe"), done)
        assertFalse(form.isShowing)
    }

    @Test fun aFailureStaysInTheFormToTryAgain() {
        cloudFailure = IOException("нет сети")
        dialogs.start()
        val form = shown()

        confirm(form, "УДАЛИТЬ")

        assertTrue(form.isShowing)
        assertTrue(said(form).toString(), said(form).contains(
            "Не удалось удалить данные из облака (нет сети). Проверьте связь и попробуйте ещё раз.",
        ))
        assertEquals(emptyList<String>(), done)

        cloudFailure = null
        assertTrue("«Удалить» can be pressed again", UiDialogs.positive(form).press())
        shown()
        assertEquals(listOf("erase", "delete user", "wipe"), done)
    }

    @Test fun firebaseAskingForAFreshSignInSaysTheCloudIsErased() {
        userRefusal = SignInAgainException()
        dialogs.start()
        val form = shown()

        confirm(form, "УДАЛИТЬ")
        val question = shown()

        assertFalse(form.isShowing)
        assertEquals("Войдите заново", UiDialogs.title(question))
        assertEquals(
            "Данные из облака удалены, но сам аккаунт можно удалить только сразу после входа. Выйдите, войдите " +
                "снова и повторите удаление.",
            UiDialogs.message(question),
        )
        assertEquals(listOf("erase"), done)
    }

    @Test fun inEnglishTheWordIsDelete() {
        AppLanguage.use(true)
        dialogs.start()
        val form = shown()

        assertEquals("Delete account", UiDialogs.title(form))
        assertTrue(said(form).toString(), said(form).contains("Type DELETE"))
        confirm(form, "УДАЛИТЬ")
        assertEquals(emptyList<String>(), done)
        confirm(form, "delete")
        assertEquals(listOf("erase", "delete user", "wipe"), done)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
