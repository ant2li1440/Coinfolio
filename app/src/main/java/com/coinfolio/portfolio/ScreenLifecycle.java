package com.coinfolio.portfolio;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.core.splashscreen.SplashScreen;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import com.google.firebase.auth.FirebaseAuth;

/**
 * What the screen does when Android creates, shows, hides and destroys it. The activity keeps
 * the fields the tests reach (auth, its listener, the logo loader); this sets them
 * up and tears them down in the same order as before.
 *
 * <p>Resume, pause and destroy arrive as lifecycle events: resume after the activity's own
 * onResume, pause and destroy before its onPause and onDestroy.
 */
final class ScreenLifecycle implements DefaultLifecycleObserver {
    /** The system splash stays until the first page is drawn, but never longer than this. */
    static final long SPLASH_LIMIT_MS = 1200;

    private final MainActivity a;

    ScreenLifecycle(MainActivity a) {
        this.a = a;
    }

    /** Before the activity's own onCreate: the splash and the theme resource. */
    void beforeCreate() {
        long started = SystemClock.uptimeMillis();
        SplashScreen.installSplashScreen(a).setKeepOnScreenCondition(() ->
                !a.screen.drawn && SystemClock.uptimeMillis() - started < SPLASH_LIMIT_MS);
        AuroraTheme.applyThemeResource(a);
    }

    /** After the activity's own onCreate: motion, colors, saved state, sign-in and the daily summary. */
    void created(Bundle state) {
        a.motion = new AuroraMotion(a, a.getPreferences(MainActivity.MODE_PRIVATE));
        a.look.updatePalette();
        AuroraTheme.applyWindow(a);
        AppLanguage.direct(a.getWindow());
        a.saved.restore(state);
        a.logos = new CoinLogoLoader(a.getApplicationContext());
        a.kit = new ViewKit(a, a.motion, a.logos, a.amounts::percentsHidden);
        a.kit.setPalette(a.look.palette);
        if (state != null) {
            a.services.history().setHorizon(state.getString("historicalHorizon"));
            a.services.history().setWindow(state.getInt("historicalWindow"));
            a.services.history().setBack(state.getInt("historicalBack"));
        }

        a.auth = FirebaseAuth.getInstance();
        loadDisplayPreferences();
        a.authListener = auth -> a.switcher.switchAccount(auth.getCurrentUser());
        a.auth.addAuthStateListener(a.authListener);
        DailySummary.schedule(a, false);
        DailySummary.scheduleWidget(a);
        WalletWork.schedule(a);
        UnlockWork.schedule(a);
        a.addOnConfigurationChangedListener(configuration -> a.look.followSystem());
        a.backs.attach();
        a.getLifecycle().addObserver(new AppGate(a, AppContainer.of(a).getAppLock(), a::dialogs));
        a.getLifecycle().addObserver(this);
        // A sign-in link opened from the email, or a link back from a wallet's app: when it started the app (not again
        // when the screen is made again), and when the app was open already.
        if (state == null) opened(a.getIntent());
        a.addOnNewIntentListener(this::opened);
    }

    /** A link opened the app ([intent]); one of the launcher's is none. */
    private void opened(Intent intent) {
        a.signIn.openLink(intent);
        a.pages.wallets().getConnection().back(intent);
    }

    /** Hidden amounts, number format, display currency and the history horizon. */
    private void loadDisplayPreferences() {
        a.amounts.load(a.getPreferences(MainActivity.MODE_PRIVATE));
        a.models.settings().applyDisplayFormat();
        a.currency.load(a.getPreferences(MainActivity.MODE_PRIVATE));
        a.services.history().loadPreferences();
    }

    @Override public void onResume(@NonNull LifecycleOwner owner) {
        resumed();
    }

    @Override public void onPause(@NonNull LifecycleOwner owner) {
        paused();
    }

    @Override public void onDestroy(@NonNull LifecycleOwner owner) {
        destroyed();
    }

    void resumed() {
        a.motion.start();
        a.foregroundActive = true;
        a.look.followSystem();
        a.models.quotesModel().tickSoon(a::loadQuotes);
        if (a.services.history().inView()) a.render();
        // The lock may have been turned over another screen, or the phone's own in the phone's settings.
        if ("security".equals(a.nav.selectedSection)) a.pages.security().refresh();
        if (a.account.activeUid != null) a.pages.wallets().getConnection().resumed();
    }

    void paused() {
        a.foregroundActive = false;
        a.motion.stop();
        a.models.quotesModel().stopTimer();
        a.services.history().cancelDownload();
    }

    void destroyed() {
        a.motion.stop();
        a.models.destroy();
        a.services.destroy();
        if (a.logos != null) a.logos.close();
        if (a.account.repository != null) a.account.repository.stop();
        if (a.authListener != null) a.auth.removeAuthStateListener(a.authListener);
        // The timers (a.timers) end with the activity's lifecycleScope, which closes with it.
    }
}
