package com.coinfolio.portfolio;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import com.coinfolio.portfolio.data.AccountDeletion;
import com.coinfolio.portfolio.data.Deletion;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import kotlinx.coroutines.CoroutineScope;

/**
 * «Удалить аккаунт и все данные» under «Аккаунт и синхронизация». Firebase deletes a user only right after a
 * sign-in, so with an older sign-in nothing is deleted: the user is asked to sign out and in again first. Otherwise
 * the form says what goes, points to saving a copy first, and deletes ([AccountDeletion]) only once the word
 * «УДАЛИТЬ» is typed.
 */
final class AccountDeletionDialogs {
    /** What the dialogs need from the activity. */
    interface Host {
        /** A question or a form, drawn by Compose (AccountDialogs.question). */
        KitDialog.Builder question();
        /** Shows a form as wide as the screen, above the keyboard (AccountDialogs.showForm). */
        void showForm(Dialog dialog);
        /** True while changes are still being sent to the cloud. */
        boolean saving();
        /** The signed-in account's e-mail, or null. */
        String email();
        /** Signs out at once, without asking. */
        void signOut();
        /** «Резервная копия» in the settings: where a copy is saved to a file. */
        void openBackups();
        /** Where the open account's work runs; another account cancels it. */
        CoroutineScope sessionScope();
    }

    private final Activity activity;
    private final ViewKit kit;
    private final Host host;
    private final AccountDeletion deletion;

    AccountDeletionDialogs(Activity activity, ViewKit kit, Host host, AccountDeletion deletion) {
        this.activity = activity;
        this.kit = kit;
        this.host = host;
        this.deletion = deletion;
    }

    /**
     * «Удалить аккаунт и все данные» chosen: waits for unsent changes, asks for a fresh sign-in,
     * or asks to confirm.
     */
    void start() {
        if (host.saving()) {
            message(text(R.string.unsaved_changes), text(R.string.wait_before_delete));
        } else if (deletion.signInTooOld()) {
            askToSignInAgain(text(R.string.sign_in_again_message));
        } else {
            confirm();
        }
    }

    /** The sign-in is too old: «Выйти» signs out, so the user can sign in and delete again. */
    private void askToSignInAgain(String message) {
        host.question().setTitle(text(R.string.sign_in_again_title)).setMessage(message)
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.do_sign_out), (d, w) -> host.signOut()).show();
    }

    private void message(String title, String message) {
        host.question().setTitle(title).setMessage(message).setPositiveButton(text(R.string.understood), null).show();
    }

    /** What goes, the advice to save a copy first, and the word to type; «Удалить» deletes only with that word. */
    private void confirm() {
        String email = host.email();
        String word = text(R.string.delete_confirm_word);
        List<FormPart> form = new ArrayList<>();
        form.add(KitForm.note(text(R.string.delete_account_what, email == null ? "" : email), 13, FormTone.INK));
        form.add(KitForm.note(text(R.string.delete_account_backup), 12, FormTone.MUTED));
        KitFieldState typed = new KitFieldState("");
        form.add(KitForm.field(text(R.string.delete_confirm_label, word), typed, FormParts.NO_WORDS,
                KitKeyboard.TEXT));
        FormTint tint = new FormTint(FormTone.NEGATIVE);
        KitLineText status = new KitLineText();
        form.add(KitForm.line(status, 12, tint, false));
        KitDialog dialog = host.question().setTitle(text(R.string.delete_account_title))
                .setForm(new DialogForm(activity, form, kit.formLook()))
                .setNegativeButton(text(R.string.cancel), null)
                .setNeutralButton(text(R.string.delete_save_copy), (d, w) -> host.openBackups())
                .setPositiveButton(text(R.string.delete), null).setCancelable(false).create();
        CoroutineScope session = host.sessionScope();
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            if (!matches(typed.getText(), word)) {
                tint.setTone(FormTone.NEGATIVE);
                status.setText(text(R.string.delete_word_wrong, word));
                return;
            }
            usable(dialog, false);
            tint.setTone(FormTone.MUTED);
            status.setText(text(R.string.deleting));
            deletion.deleteIn(session, result -> answered(dialog, result, tint, status));
        });
        host.showForm(dialog);
    }

    /** What deleting came to: an error stays in the form, to try again; anything else closes it. */
    private void answered(KitDialog dialog, Deletion result, FormTint tint, KitLineText status) {
        if (result instanceof Deletion.Failed) {
            usable(dialog, true);
            tint.setTone(FormTone.NEGATIVE);
            status.setText(((Deletion.Failed) result).getMessage());
            return;
        }
        dialog.dismiss();
        if (result instanceof Deletion.SignInAgain) {
            boolean erased = ((Deletion.SignInAgain) result).getCloudErased();
            askToSignInAgain(text(erased ? R.string.sign_in_again_erased : R.string.sign_in_again_message));
        }
    }

    /** The form's buttons while deleting: none can be pressed until it answers. */
    private static void usable(KitDialog dialog, boolean usable) {
        dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, usable);
        dialog.setButtonUsable(DialogInterface.BUTTON_NEGATIVE, usable);
        dialog.setButtonUsable(DialogInterface.BUTTON_NEUTRAL, usable);
    }

    /** [typed] is the confirming [word], whatever its case and the spaces around it. */
    static boolean matches(String typed, String word) {
        Locale locale = Texts.locale();   // a Turkish «i» is «İ» in capitals
        return typed.trim().toUpperCase(locale).equals(word.toUpperCase(locale));
    }

    /** The app's text [id] in the language it shows ([Texts]), with [args] in its places. */
    private String text(int id, Object... args) {
        return Texts.get(activity, id, args);
    }
}
