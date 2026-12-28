package com.coinfolio.portfolio

import android.app.Activity
import android.content.DialogInterface
import com.coinfolio.portfolio.data.SealedBackup
import com.coinfolio.portfolio.ui.kit.DialogForm
import com.coinfolio.portfolio.ui.kit.FormLook
import com.coinfolio.portfolio.ui.kit.FormPart
import com.coinfolio.portfolio.ui.kit.FormTint
import com.coinfolio.portfolio.ui.kit.FormTone
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFieldWords
import com.coinfolio.portfolio.ui.kit.KitForm
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import com.coinfolio.portfolio.ui.kit.KitLineText
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The forms that ask for the password of a copy (SealedBackup): a new one, typed twice, and the one a chosen file was
 * made with. The password is kept nowhere: a new one is turned into a key at once, and the form is in no screenshot.
 */
internal class BackupPassword @JvmOverloads constructor(
    private val activity: Activity,
    private val host: Host,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    /** What the forms need of the screen. */
    interface Host {
        /** Where the open account's work runs; cancelled when another account or portfolio is opened. */
        fun sessionScope(): CoroutineScope
        fun question(): KitDialog.Builder

        /** The colours of a form now. */
        fun formLook(): FormLook

        /** Shows [dialog], a form, across the screen. */
        fun showForm(dialog: KitDialog)
    }

    /** Opens the chosen file with the password typed, and says in [answer] how it went. */
    fun interface Opening {
        fun with(password: String, answer: Answer)
    }

    /** Why the file was not opened, or null once it was. */
    fun interface Answer {
        fun told(wrong: String?)
    }

    /** What a form for a new password says: its [title], a [message] and the button that goes on ([next]). */
    class Words(val title: String, val message: String, val next: String)

    /**
     * Asks for a new password, saying [words], and gives [chosen] the key made of it. When [optional], both fields may
     * be left empty: [chosen] gets null, no password.
     */
    fun choose(words: Words, optional: Boolean, chosen: Consumer<SealedBackup.Key?>) {
        val first = KitFieldState("")
        val second = KitFieldState("")
        val form = Form(
            KitForm.note(words.message, TEXT_SP, FormTone.INK),
            KitForm.note(text(R.string.backup_password_lost), NOTE_SP, FormTone.MUTED),
            KitForm.field(text(R.string.backup_password_new, SealedBackup.SHORTEST), first, NO_WORDS, SECRET),
            KitForm.field(text(R.string.backup_password_again), second, NO_WORDS, SECRET),
        )
        if (optional) form.parts.add(2, KitForm.note(text(R.string.backup_password_optional), NOTE_SP, FormTone.MUTED))
        form.show(words.title, words.next) { dialog ->
            val password = first.text
            val wrong = wrong(password, second.text)
            if (optional && password.isEmpty() && second.text.isEmpty()) {
                dialog.dismiss()
                chosen.accept(null)
            } else if (wrong != null) {
                form.say(text(wrong), FormTone.NEGATIVE)
            } else {
                form.busy(dialog, text(R.string.backup_password_making))
                host.sessionScope().launch {
                    val key = withContext(work) { SealedBackup.key(password) }
                    dialog.dismiss()
                    chosen.accept(key)
                }.invokeOnCompletion { if (it != null) dialog.dismiss() }
            }
        }
    }

    /** Asks for the password of a chosen file until it opens the file. */
    fun ask(opening: Opening) {
        val typed = KitFieldState("")
        val form = Form(
            KitForm.note(text(R.string.backup_password_ask), TEXT_SP, FormTone.INK),
            KitForm.field(text(R.string.backup_password), typed, NO_WORDS, SECRET),
        )
        form.show(text(R.string.backup_password_title), text(R.string.backup_open)) { dialog ->
            form.busy(dialog, text(R.string.backup_opening))
            opening.with(typed.text) { wrong ->
                if (wrong == null) dialog.dismiss() else form.ready(dialog, wrong)
            }
        }
    }

    /** What is wrong with a new password, or null. */
    private fun wrong(password: String, again: String): Int? = when {
        password.length < SealedBackup.SHORTEST -> R.string.backup_password_short
        password != again -> R.string.backup_password_differs
        else -> null
    }

    /** A form of [first] parts and a line under them that says what is being done or what is wrong. */
    private inner class Form(vararg first: FormPart) {
        val parts = first.toMutableList()
        private val tint = FormTint(FormTone.NEGATIVE)
        private val status = KitLineText()

        fun say(what: String, tone: FormTone) {
            tint.tone = tone
            status.setText(what)
        }

        /** Something is being done: the form waits. */
        fun busy(dialog: KitDialog, what: String) {
            dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, false)
            say(what, FormTone.MUTED)
        }

        /** It did not work out, for the reason [wrong]: the form can be used again. */
        fun ready(dialog: KitDialog, wrong: String) {
            dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, true)
            say(wrong, FormTone.NEGATIVE)
        }

        fun show(title: String, next: String, go: (KitDialog) -> Unit) {
            val drawn = DialogForm(activity, parts + KitForm.line(status, NOTE_SP, tint, false), host.formLook())
            val dialog = host.question().setTitle(title).setForm(drawn)
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(next, null).create()
            dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE) { go(dialog) }
            ScreenGuard.secret(dialog)
            host.showForm(dialog)
        }
    }

    private fun text(id: Int, vararg args: Any): String = Texts.get(activity, id, *args)

    private companion object {
        const val TEXT_SP = 13
        const val NOTE_SP = 12
        val SECRET = KitKeyboard.PASSWORD
        val NO_WORDS = KitFieldWords("", "")
    }
}
