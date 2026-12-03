package com.coinfolio.portfolio

import android.content.Context
import com.coinfolio.portfolio.data.SettingsRepository

/**
 * The app's shared objects, created once per process and handed to screens and workers.
 * Kept by hand instead of a DI framework while the app is small.
 */
class AppContainer(context: Context) {
    private val app = context.applicationContext

    val settings: SettingsRepository by lazy { SettingsRepository(app) }

    companion object {
        /** The container of the running process. */
        @JvmStatic fun of(context: Context): AppContainer =
            (context.applicationContext as CoinfolioApplication).container
    }
}
