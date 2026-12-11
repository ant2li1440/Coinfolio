package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.os.Looper;

import androidx.compose.ui.test.junit4.AndroidComposeTestRule_androidKt;
import androidx.compose.ui.test.junit4.ComposeTestRule;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.Arrays;

/**
 * Sign-out asks first, refuses while changes are still being sent, closes the Firebase session and forgets the Google
 * account chosen.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class SignInTest {
    @Rule public final ComposeTestRule compose = AndroidComposeTestRule_androidKt.createEmptyComposeRule();

    private ActivityController<MainActivity> controller;
    private final ScreensVisualTest fixture = new ScreensVisualTest();
    private final FakeGoogleAccounts accounts = new FakeGoogleAccounts();

    @Before public void start() throws Exception {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        AppContainer.of(RuntimeEnvironment.getApplication()).replaceGoogleAccounts(accounts);
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
        fixture.seed();
        fixture.invoke("render");
        idle();
    }

    @After public void stop() {
        AppLanguage.use(false);
        controller.pause().stop().destroy();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** The dialog shown last (drawn by Compose or not), once Compose has drawn it. */
    private Dialog latest() {
        idle();
        ComposeWindowsKt.waitForIdleIfShown(compose);
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull("a dialog is shown", dialog);
        return dialog;
    }

    /** Title, message and the buttons shown (null where a button is not offered). */
    private static java.util.List<String> said(Dialog dialog) {
        return Arrays.asList(UiDialogs.title(dialog), UiDialogs.message(dialog),
                shown(UiDialogs.negative(dialog)), shown(UiDialogs.positive(dialog)));
    }

    private static String shown(UiDialogs.Button button) {
        return button.getShown() ? button.getText() : null;
    }

    private FirebaseAuth auth() throws Exception {
        return (FirebaseAuth) fixture.get("auth");
    }

    @Test public void signOutRefusesWhileChangesAreBeingSent() throws Exception {
        fixture.set("outstanding", 1);

        fixture.activity.signIn.signOut();
        Dialog dialog = latest();

        assertEquals(Arrays.asList("Есть несохранённые изменения",
                "Дождитесь сохранения. Выход сейчас может прервать отправку изменений.", null, "Понятно"),
                said(dialog));
        UiDialogs.positive(dialog).press();
        idle();
        assertFalse(dialog.isShowing());
        verify(auth(), never()).signOut();
        assertEquals(0, accounts.getForgotten());
    }

    @Test public void signOutAsksAndThenSignsOut() throws Exception {
        fixture.activity.signIn.signOut();
        Dialog dialog = latest();
        assertEquals(Arrays.asList("Выйти из аккаунта?",
                "Портфель останется в вашем аккаунте. Для следующего входа потребуется интернет.",
                "Отмена", "Выйти"), said(dialog));

        UiDialogs.positive(dialog).press();
        idle();

        verify(auth()).signOut();
        assertEquals("Android forgets the Google account chosen", 1, accounts.getForgotten());
    }

    @Test public void cancellingSignOutKeepsTheAccount() throws Exception {
        fixture.activity.signIn.signOut();
        Dialog dialog = latest();

        UiDialogs.negative(dialog).press();
        idle();

        assertFalse(dialog.isShowing());
        verify(auth(), never()).signOut();
    }

    @Test public void bothSignOutDialogsAreDrawnByCompose() throws Exception {
        fixture.activity.signIn.signOut();
        Dialog question = latest();
        assertEquals("KitDialog", question.getClass().getSimpleName());
        UiDialogs.negative(question).press();
        idle();

        fixture.set("outstanding", 1);
        fixture.activity.signIn.signOut();
        Dialog refusal = latest();
        assertEquals("Есть несохранённые изменения", UiDialogs.title(refusal));
        assertEquals("KitDialog", refusal.getClass().getSimpleName());
    }

    @Test public void signOutIsAskedInEnglish() throws Exception {
        AppLanguage.use(true);

        fixture.activity.signIn.signOut();

        assertEquals(Arrays.asList("Sign out?",
                "The portfolio stays in your account. Signing in again requires the internet.",
                "Cancel", "Sign out"), said(latest()));
    }

    @Test public void unsavedChangesAreExplainedInEnglish() throws Exception {
        fixture.set("outstanding", 1);
        AppLanguage.use(true);

        fixture.activity.signIn.signOut();

        assertEquals(Arrays.asList("There are unsaved changes",
                "Wait for saving to finish. Signing out now may interrupt sending changes.", null, "OK"),
                said(latest()));
    }
}
