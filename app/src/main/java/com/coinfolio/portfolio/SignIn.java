package com.coinfolio.portfolio;

import android.content.Intent;

import androidx.lifecycle.ViewModelProvider;

import com.coinfolio.portfolio.ui.login.LoginViewModel;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.firebase.auth.FirebaseUser;

/**
 * Google sign-in and sign-out: the Google client, the login ViewModel that turns a Google account
 * into a Firebase session, the answer of the Google account picker, and the sign-out question.
 */
final class SignIn {
    private final MainActivity a;
    private GoogleSignInClient google;

    SignIn(MainActivity a) {
        this.a = a;
    }

    LoginViewModel loginModel() {
        return new ViewModelProvider(a, LoginViewModel.factory(AppContainer.of(a).getAuth()))
                .get(LoginViewModel.class);
    }

    GoogleSignInClient googleClient() {
        if (google == null) google = GoogleSignIn.getClient(a,
                new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestIdToken(a.getString(R.string.default_web_client_id)).requestEmail().build());
        return google;
    }

    /** The Google account picker answered; [data] is null when it was closed. */
    void answered(Intent data) {
        if (data == null) return;
        try {
            String token = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class).getIdToken();
            loginModel().onGoogleAccount(token);
        } catch (ApiException e) {
            loginModel().onGoogleFailure(e.getStatusCode());
        }
    }

    /** The signed-in Firebase user, or null before onCreate and when signed out. */
    FirebaseUser currentUser() {
        return a.auth == null ? null : a.auth.getCurrentUser();
    }

    /** Asks before signing out; refuses while changes are still being sent. */
    void signOut() {
        if (a.services.sync().saving()) {
            a.dialogs().question().setTitle("Есть несохранённые изменения")
                    .setMessage("Дождитесь сохранения. Выход сейчас может прервать отправку изменений.")
                    .setPositiveButton("Понятно", null).show();
            return;
        }
        a.dialogs().question().setTitle("Выйти из аккаунта?")
                .setMessage("Портфель останется в вашем аккаунте. Для следующего входа потребуется интернет.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Выйти", (d, w) -> {
                    googleClient().signOut();
                    a.auth.signOut();
                }).show();
    }
}
