package com.coinfolio.portfolio;

import android.app.Application;
import androidx.work.Configuration;
import com.coinfolio.portfolio.domain.UserTexts;

/**
 * Start the scheduler on first use by a signed-in portfolio or a scheduled worker. Open only for the unit tests' own
 * subclass (TestCoinfolioApplication), which Robolectric runs in its place.
 */
public class CoinfolioApplication extends Application implements Configuration.Provider {
    private AppContainer container;

    /** Shared repositories; created on first use. */
    public synchronized AppContainer getContainer() {
        if (container == null) container = new AppContainer(this);
        return container;
    }

    @Override public void onCreate() {
        super.onCreate();
        AppLanguage.init(this);  // before any screen, widget or worker builds text
        UserTexts.use((id, args) -> args.length == 0 ? Texts.get(this, id) : Texts.get(this, id, args));
        // Crashlytics sends nothing until the user agrees in the settings (the manifest keeps it off).
        getContainer().getSettings().applyCrashReports();
        // Analytics collects nothing until the user agrees in the settings (the manifest keeps it off).
        getContainer().getSettings().applyUsageStats();
    }

    @Override public Configuration getWorkManagerConfiguration() {
        return new Configuration.Builder().build();
    }
}
