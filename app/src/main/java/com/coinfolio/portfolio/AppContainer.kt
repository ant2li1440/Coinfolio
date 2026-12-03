package com.coinfolio.portfolio

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.coinfolio.portfolio.data.AuthGateway
import com.coinfolio.portfolio.data.BackupFiles
import com.coinfolio.portfolio.data.CoinSearch
import com.coinfolio.portfolio.data.ExchangeRepository
import com.coinfolio.portfolio.data.FirebaseAuthGateway
import com.coinfolio.portfolio.data.LiveQuoteSources
import com.coinfolio.portfolio.data.QuoteSources
import com.coinfolio.portfolio.data.QuotesRepository
import com.coinfolio.portfolio.data.SettingsRepository
import com.google.firebase.auth.FirebaseAuth

/**
 * The app's shared objects, created once per process and handed to screens and workers.
 * Kept by hand instead of a DI framework while the app is small.
 */
class AppContainer(context: Context) {
    private val app = context.applicationContext

    val settings: SettingsRepository by lazy { SettingsRepository(app) }

    /** The user's JSON and Excel copies, read and written off the main thread. */
    val files: BackupFiles by lazy { BackupFiles(app.contentResolver) }

    /** Binance and OKX keys and balances. */
    val exchanges: ExchangeRepository by lazy { ExchangeRepository(app) }

    /** Coin search of the add-coin dialog. */
    val coinSearch: CoinSearch by lazy { CoinSearch() }

    private var quoteSources: QuoteSources = LiveQuoteSources

    val quotes: QuotesRepository by lazy { QuotesRepository(app, quoteSources) }

    /** Tests that must not reach CoinGecko or the exchanges put fakes here before the first refresh. */
    @VisibleForTesting fun replaceQuoteSources(sources: QuoteSources) { quoteSources = sources }

    private val firebaseAuth: AuthGateway by lazy { FirebaseAuthGateway { FirebaseAuth.getInstance() } }
    private var authOverride: AuthGateway? = null

    /** Firebase is reached only when a sign-in starts. */
    val auth: AuthGateway get() = authOverride ?: firebaseAuth

    /** Tests that must not reach Firebase put a fake here before the screen asks for it. */
    @VisibleForTesting fun replaceAuth(gateway: AuthGateway) { authOverride = gateway }

    companion object {
        /** The container of the running process. */
        @JvmStatic fun of(context: Context): AppContainer =
            (context.applicationContext as CoinfolioApplication).container
    }
}
