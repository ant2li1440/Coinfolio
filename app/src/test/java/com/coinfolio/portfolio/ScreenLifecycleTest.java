package com.coinfolio.portfolio;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/** The screen is set up on create, knows when it is in front, and lets go of sign-in on destroy. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w393dp-h852dp-xxhdpi")
public class ScreenLifecycleTest {
    private ActivityController<MainActivity> controller;

    @Before public void start() {
        if (FirebaseApp.getApps(RuntimeEnvironment.getApplication()).isEmpty())
            FirebaseApp.initializeApp(RuntimeEnvironment.getApplication());
        AppLanguage.use(false);
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light");
        OfflineQuotes.install(RuntimeEnvironment.getApplication());
        controller = Robolectric.buildActivity(MainActivity.class);
    }

    @Test public void createSetsUpTheScreenAndListensForSignIn() {
        MainActivity activity = controller.create().get();
        assertNotNull(activity.motion);
        assertNotNull(activity.logos);
        assertNotNull(activity.kit);
        assertNotNull(activity.auth);
        assertNotNull("sign-in changes are followed", activity.authListener);
        controller.destroy();
    }

    @Test public void foregroundFollowsResumeAndPause() {
        MainActivity activity = controller.setup().get();
        assertTrue(activity.foregroundActive);
        controller.pause();
        assertFalse(activity.foregroundActive);
        controller.resume();
        assertTrue(activity.foregroundActive);
        controller.pause().stop().destroy();
    }

    @Test public void destroyStopsFollowingSignIn() {
        MainActivity activity = controller.setup().get();
        FirebaseAuth real = activity.auth;
        FirebaseAuth.AuthStateListener listener = activity.authListener;
        real.removeAuthStateListener(listener);
        FirebaseAuth auth = mock(FirebaseAuth.class);
        activity.auth = auth;
        controller.pause().stop().destroy();
        verify(auth).removeAuthStateListener(listener);
    }

    @Test public void theSignedInUserComesFromAuth() {
        MainActivity activity = controller.setup().get();
        activity.auth.removeAuthStateListener(activity.authListener);
        FirebaseAuth auth = mock(FirebaseAuth.class);
        com.google.firebase.auth.FirebaseUser user = mock(com.google.firebase.auth.FirebaseUser.class);
        org.mockito.Mockito.when(auth.getCurrentUser()).thenReturn(user);
        activity.auth = auth;
        org.junit.Assert.assertSame(user, activity.signIn.currentUser());
        activity.auth = null;
        org.junit.Assert.assertNull(activity.signIn.currentUser());
        activity.auth = auth;
        controller.pause().stop().destroy();
    }
}
