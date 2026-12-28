package com.coinfolio.portfolio

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coinfolio.portfolio.data.wallets.NetworkReading
import com.coinfolio.portfolio.data.wallets.WalletsState
import com.coinfolio.portfolio.data.wallets.worthOver
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The connected wallets are read again in the background by WorkManager, every [EVERY_HOURS] hours while any is
 * connected, only with a network and when the battery is not low; the device or the wallet's app is not needed for it,
 * only the public addresses. What was found is there when the app is opened, and the widget counts it.
 */
object WalletWork {
    const val WORK = "wallets"

    const val EVERY_HOURS = 6L

    /** What the app read itself this recently is not read again. */
    private const val FRESH_MILLIS = 60 * 60_000L

    /** How many times in all a reading no node answered is tried, and how long after the first try the second is. */
    private const val TRIES = 3
    private const val RETRY_MINUTES = 10L

    /** Called when the app starts, when a wallet is read by hand and when another account signs in. */
    @JvmStatic fun schedule(c: Context) {
        val work = WorkManager.getInstance(c.applicationContext)
        if (state(c).addresses.isEmpty()) {
            work.cancelUniqueWork(WORK)
            // Without a wallet there are no collectibles whose pictures could be shown.
            AppContainer.of(c).run { scope.launch(Dispatchers.IO) { nftPictures.forgetAll() } }
            return
        }
        val allowed = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true)
        val request = PeriodicWorkRequest.Builder(WalletWorker::class.java, EVERY_HOURS, TimeUnit.HOURS)
            .setConstraints(allowed.build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_MINUTES, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun state(c: Context): WalletsState = AppContainer.of(c).walletRepository.state.value

    /** Whether some address was not read since [since]. */
    private fun WalletsState.staleSince(since: Long) = addresses.any { (readings[it.id]?.at ?: 0) < since }

    /** Whether no node answered about any address: the phone is offline after all, rather than a network down. */
    private val WalletsState.unanswered: Boolean
        get() = readings.values.flatMap { it.networks }.none { it is NetworkReading.Read }

    /** One reading of every address; tried again later, each time after longer, while no node answers. */
    class WalletWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val c = applicationContext
            withContext(Dispatchers.IO) { AppContainer.of(c).nftPictures.dropOld() }
            val before = state(c)
            if (before.addresses.isEmpty()) schedule(c)
            if (!before.staleSince(System.currentTimeMillis() - FRESH_MILLIS)) return Result.success()
            AppContainer.of(c).walletRepository.refresh()
            val read = state(c)
            DailySummary.walletsRead(c, read::worthOver)
            return if (read.unanswered && runAttemptCount < TRIES - 1) Result.retry() else Result.success()
        }
    }
}
