package com.coinfolio.portfolio;

import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.lifecycle.ViewModelProvider;

import com.coinfolio.portfolio.ui.UiText;
import com.coinfolio.portfolio.ui.kit.DialogForm;
import com.coinfolio.portfolio.ui.kit.FormPart;
import com.coinfolio.portfolio.ui.kit.FormTint;
import com.coinfolio.portfolio.ui.kit.FormTone;
import com.coinfolio.portfolio.ui.kit.KitFieldState;
import com.coinfolio.portfolio.ui.kit.KitForm;
import com.coinfolio.portfolio.ui.kit.KitKeyboard;
import com.coinfolio.portfolio.ui.kit.KitLineText;
import com.coinfolio.portfolio.ui.login.LoginViewModel;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.List;

/**
 * Sign-in and sign-out: the login ViewModel that asks Google for an account (Credential Manager) and turns it into a
 * Firebase session, sign-in by a link sent by email (the address asked for, the link opened in the app), and the
 * sign-out question.
 */
final class SignIn {
    /** «Войти по ссылке на почту» in FormMemory: the address typed is kept across a recreation. */
    static final String EMAIL = "emailLink";

    private final MainActivity a;

    SignIn(MainActivity a) {
        this.a = a;
    }

    LoginViewModel loginModel() {
        AppContainer container = AppContainer.of(a);
        return new ViewModelProvider(a, LoginViewModel.factory(container.getAuth(), container.getGoogleAccounts(),
                container.getSignInLinkEmail())).get(LoginViewModel.class);
    }

    /** The Google button was pressed: Google's choice of account opens over the screen. */
    void start() {
        loginModel().signIn(a);
    }

    /**
     * «Войти по ссылке на почту»: the address is asked for (the last one a link went to, to start from), and «Отправить
     * ссылку» sends the link, the form open and its button unusable until Firebase answers; what is wrong is said under
     * the field. Once sent, the form gives way to where the link went. The address typed is kept across a recreation
     * (FormMemory), and the form opens again with it.
     */
    void askEmail() {
        LoginViewModel model = loginModel();
        String waiting = model.getEmailWaiting();
        FormMemory.Form kept = a.formMemory.open(EMAIL, new Bundle());
        KitFieldState email = kept.field("email", waiting == null ? "" : waiting);
        FormTint tint = new FormTint(FormTone.NEGATIVE);
        KitLineText status = new KitLineText();
        KitDialog dialog = emailForm(R.string.email_link_title, R.string.email_link_about, email, tint, status)
                .setNegativeButton(text(R.string.cancel), null).setPositiveButton(text(R.string.send_link), null)
                .create();
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            String typed = email.getText().trim();
            dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, false);
            tint.setTone(FormTone.MUTED);
            status.setText(text(R.string.sending_link));
            model.sendLink(typed, wrong -> {
                if (a.isDestroyed()) return kotlin.Unit.INSTANCE;  // the form went with the screen
                if (wrong == null) {
                    dialog.dismiss();
                    linkSent(typed);
                } else {
                    dialog.setButtonUsable(DialogInterface.BUTTON_POSITIVE, true);
                    tint.setTone(FormTone.NEGATIVE);
                    status.setText(wrong.said(a));
                }
                return kotlin.Unit.INSTANCE;
            });
        });
        a.dialogs().showForm(dialog);
        kept.shown(dialog);
    }

    /** Where the link went, and that it is to be opened on this phone. */
    private void linkSent(String email) {
        a.dialogs().question().setTitle(text(R.string.email_link_sent_title))
                .setMessage(text(R.string.email_link_sent, email))
                .setPositiveButton(text(R.string.understood), null).show();
    }

    /**
     * A link opened in the app ([intent]): a sign-in link signs in, with the address it was sent to, asked for when it
     * is not kept here; signed in already, it is said so. Anything else is left alone.
     */
    void openLink(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return;
        String link = data.toString();
        LoginViewModel model = loginModel();
        if (!model.isSignInLink(link)) return;
        if (currentUser() != null) {
            a.toast(text(R.string.already_signed_in));
            return;
        }
        if (!model.openLink(link)) askEmailFor(link);
    }

    /** The sign-in [link] was asked for on another phone: the address it was sent to signs in with it. */
    private void askEmailFor(String link) {
        LoginViewModel model = loginModel();
        KitFieldState email = new KitFieldState("");
        FormTint tint = new FormTint(FormTone.NEGATIVE);
        KitLineText status = new KitLineText();
        KitDialog dialog = emailForm(R.string.email_link_confirm_title, R.string.email_link_confirm_about, email, tint,
                status).setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.do_sign_in), null).create();
        dialog.setButtonAction(DialogInterface.BUTTON_POSITIVE, () -> {
            UiText wrong = model.signInWithLink(email.getText(), link);
            if (wrong == null) dialog.dismiss();
            else status.setText(wrong.said(a));
        });
        a.dialogs().showForm(dialog);
    }

    /** A form titled [title]: what it is for ([about]), the address field, and a line for what is wrong. */
    private KitDialog.Builder emailForm(int title, int about, KitFieldState email, FormTint tint, KitLineText status) {
        List<FormPart> form = new ArrayList<>();
        form.add(KitForm.note(text(about), 13, FormTone.INK));
        form.add(KitForm.field(text(R.string.email_address), email, FormParts.NO_WORDS, KitKeyboard.EMAIL));
        form.add(KitForm.line(status, 12, tint, false));
        return a.dialogs().question().setTitle(text(title)).setForm(new DialogForm(a, form, a.kit.formLook()));
    }

    /** The signed-in Firebase user, or null before onCreate and when signed out. */
    FirebaseUser currentUser() {
        return a.auth == null ? null : a.auth.getCurrentUser();
    }

    /** Asks before signing out; refuses while changes are still being sent. */
    void signOut() {
        if (a.services.sync().saving()) {
            a.dialogs().question().setTitle(text(R.string.unsaved_changes))
                    .setMessage(text(R.string.wait_before_sign_out))
                    .setPositiveButton(text(R.string.understood), null).show();
            return;
        }
        a.dialogs().question().setTitle(text(R.string.sign_out_question))
                .setMessage(text(R.string.sign_out_message))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.do_sign_out), (d, w) -> signOutNow()).show();
    }

    /** Signs out at once, without asking: deleting the account asks for a fresh sign-in this way. */
    void signOutNow() {
        loginModel().signedOut();
        a.auth.signOut();
    }

    /** The app's text [id] in the language it shows ([Texts]), with [args] in its places. */
    private String text(int id, Object... args) {
        return Texts.get(a, id, args);
    }
}
