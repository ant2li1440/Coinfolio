package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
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

/** Each answer from a started screen reaches the part that asked for it, and no other. */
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
        files.asked(FileRequests.IMPORT);
        assertEquals("visual-fixture", files.fileRequestUid);
        fixture.activity.results.answered(FileRequests.IMPORT, Activity.RESULT_CANCELED, null);
        assertNull(files.fileRequestUid);
    }

    @Test public void aSignInAnswerLeavesAWaitingFileRequestAlone() {
        FileRequests files = fixture.activity.services.files();
        files.asked(FileRequests.EXPORT);
        fixture.activity.results.answered(ActivityResults.LOGIN, Activity.RESULT_CANCELED, null);
        fixture.activity.results.answered(BackupFolder.REQUEST, Activity.RESULT_CANCELED, null);
        assertEquals("visual-fixture", files.fileRequestUid);
    }
}
