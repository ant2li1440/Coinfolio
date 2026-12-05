package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.verify;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Looper;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

/** Sign-out asks first, refuses while changes are still being sent, and closes both sessions. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class SignInTest {
    private ActivityController<MainActivity> controller;
    private final ScreensVisualTest fixture = new ScreensVisualTest();

    @Before public void start() throws Exception {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        I18n.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
        fixture.seed();
        fixture.invoke("render");
        idle();
    }

    @After public void stop() {
        controller.pause().stop().destroy();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static AlertDialog latest() {
        AlertDialog dialog = (AlertDialog) ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("a dialog is shown", dialog);
        return dialog;
    }

    @Test public void signOutRefusesWhileChangesAreBeingSent() throws Exception {
        fixture.set("outstanding", 1);

        fixture.activity.signIn.signOut();
        idle();

        assertEquals("Есть несохранённые изменения", shadowOf(latest()).getTitle().toString());
    }

    @Test public void signOutAsksAndThenSignsOut() throws Exception {
        fixture.activity.signIn.signOut();
        idle();
        AlertDialog dialog = latest();
        assertEquals("Выйти из аккаунта?", shadowOf(dialog).getTitle().toString());

        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        idle();

        verify((FirebaseAuth) fixture.get("auth")).signOut();
    }

    @Test public void aClosedAccountPickerChangesNothing() {
        fixture.activity.signIn.answered(null);
    }
}
