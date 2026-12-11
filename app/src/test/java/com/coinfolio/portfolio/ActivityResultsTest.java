package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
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

/**
 * Each answer from a started screen reaches the part that asked for it, and no other — as Android delivers it,
 * through the activity, also after the screen was made again.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class ActivityResultsTest {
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
    }

    @After public void stop() {
        controller.pause().stop().destroy();
    }

    @Test public void aCancelledFilePickerClosesTheFileRequest() {
        FileRequests files = fixture.activity.services.files();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        files.asked(FileRequests.IMPORT);
        fixture.activity.results.pickFile(FileRequests.IMPORT, picker);
        assertEquals("visual-fixture", files.fileRequestUid);

        shadowOf(fixture.activity).receiveResult(picker, Activity.RESULT_CANCELED, null);

        assertNull(files.fileRequestUid);
    }

    @Test public void aSignInAnswerLeavesAWaitingFileRequestAlone() {
        FileRequests files = fixture.activity.services.files();
        Intent export = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        Intent login = new Intent("com.google.android.gms.auth.GOOGLE_SIGN_IN");
        Intent folder = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        files.asked(FileRequests.EXPORT);
        fixture.activity.results.pickFile(FileRequests.EXPORT, export);
        fixture.activity.results.signIn(login);
        fixture.activity.results.pickFolder(folder);

        shadowOf(fixture.activity).receiveResult(login, Activity.RESULT_CANCELED, null);
        shadowOf(fixture.activity).receiveResult(folder, Activity.RESULT_CANCELED, null);

        assertEquals("visual-fixture", files.fileRequestUid);
        assertEquals(FileRequests.EXPORT, files.fileRequestKind);
    }

    @Test public void eachFileKindOpensItsOwnPicker() {
        Intent excel = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/vnd.ms-excel");
        fixture.activity.services.files().asked(FileRequests.EXCEL);

        fixture.activity.results.pickFile(FileRequests.EXCEL, excel);

        ShadowActivity.IntentForResult started = shadowOf(fixture.activity).getNextStartedActivityForResult();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, started.intent.getAction());
        assertEquals("application/vnd.ms-excel", started.intent.getType());
    }

    @Test public void anAnswerAfterTheScreenWasMadeAgainReachesThePartThatAsked() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        fixture.activity.folder.request(picker);
        int request = shadowOf(fixture.activity).getNextStartedActivityForResult().requestCode;

        controller.recreate();
        fixture.activity = controller.get();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("the request survives with the screen", "visual-fixture", fixture.activity.folder.requestUid);

        fixture.activity.getActivityResultRegistry().dispatchResult(request, Activity.RESULT_CANCELED, null);

        assertNull("the folder heard the answer", fixture.activity.folder.requestUid);
    }
}
