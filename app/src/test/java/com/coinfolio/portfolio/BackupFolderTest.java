package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;

import com.google.firebase.FirebaseApp;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowToast;

/** The backup folder picker is opened for the open account, and its answer is kept only for that account. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class BackupFolderTest {
    private ActivityController<MainActivity> controller;
    private final ScreensVisualTest fixture = new ScreensVisualTest();

    @Before public void start() throws Exception {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        fixture.activity = controller.get();
        fixture.seed();
        shadowOf(Looper.getMainLooper()).idle();
        ShadowToast.reset();
    }

    @After public void stop() {
        controller.pause().stop().destroy();
    }

    private static Intent folder() {
        return new Intent().setData(Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ABackups"));
    }

    @Test public void requestRemembersTheAccountAndOpensThePicker() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);

        fixture.activity.folder.request(picker);

        assertEquals("visual-fixture", fixture.activity.folder.requestUid);
        ShadowActivity.IntentForResult started = shadowOf(fixture.activity).getNextStartedActivityForResult();
        assertEquals(BackupFolder.REQUEST, started.requestCode);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, started.intent.getAction());
    }

    @Test public void aClosedPickerForgetsTheRequest() {
        fixture.activity.folder.requestUid = "visual-fixture";

        fixture.activity.folder.answered(Activity.RESULT_CANCELED, null);

        assertNull(fixture.activity.folder.requestUid);
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    @Test public void anAnswerForAnotherAccountIsIgnored() {
        fixture.activity.folder.requestUid = "someone-else";

        fixture.activity.folder.answered(Activity.RESULT_OK, folder());

        assertNull(fixture.activity.folder.requestUid);
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    @Test public void theActivityHandsThePickerAnswerToTheFolder() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        fixture.activity.folder.request(picker);

        shadowOf(fixture.activity).receiveResult(picker, Activity.RESULT_CANCELED, null);

        assertNull(fixture.activity.folder.requestUid);
    }
}
