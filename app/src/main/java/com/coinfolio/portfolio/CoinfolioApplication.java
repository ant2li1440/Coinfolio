package com.coinfolio.portfolio;

import android.app.Application;
import androidx.work.Configuration;

/** Start the scheduler on first use by a signed-in portfolio or a scheduled worker. */
public final class CoinfolioApplication extends Application implements Configuration.Provider {
    @Override public Configuration getWorkManagerConfiguration() {
        return new Configuration.Builder().build();
    }
}
