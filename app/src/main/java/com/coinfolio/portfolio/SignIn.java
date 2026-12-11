package com.coinfolio.portfolio;

import androidx.lifecycle.ViewModelProvider;

import com.coinfolio.portfolio.ui.login.LoginViewModel;
import com.google.firebase.auth.FirebaseUser;

/**
 * Google sign-in and sign-out: the login ViewModel that asks Google for an account (Credential Manager) and turns it
 * into a Firebase session, and the sign-out question.
 */
final class SignIn {
    private final MainActivity a;

    SignIn(MainActivity a) {
        this.a = a;
    }

    LoginViewModel loginModel() {
        AppContainer container = AppContainer.of(a);
        return new ViewModelProvider(a, LoginViewModel.factory(container.getAuth(), container.getGoogleAccounts()))
                .get(LoginViewModel.class);
    }

    /** The Google button was pressed: Google's choice of account opens over the screen. */
    void start() {
        loginModel().signIn(a);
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
                .setPositiveButton(text(R.string.do_sign_out), (d, w) -> {
                    loginModel().signedOut();
                    a.auth.signOut();
                }).show();
    }

    /** The app's text [id] in the language it shows ([Texts]), with [args] in its places. */
    private String text(int id, Object... args) {
        return Texts.get(a, id, args);
    }
}
