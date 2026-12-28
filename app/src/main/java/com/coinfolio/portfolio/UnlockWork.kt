package com.coinfolio.portfolio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.coinfolio.portfolio.data.unlocks.Unlock
import com.coinfolio.portfolio.data.unlocks.UnlockCalendar
import com.coinfolio.portfolio.data.unlocks.UnlockNote
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * A word on the eve of the day tokens of the user's coins are released. The phone itself looks once a day, by the
 * schedules it has; those on Coinfolio's site are asked for first, which tells the site nothing of the coins.
 */
internal object UnlockWork {
    const val WORK = "unlock-reminders"
    const val CHANNEL = "unlocks"
    const val NOTIFICATION_ID = 3201
    private const val TOLD = "unlocksTold"

    /** When the phone looks, by its own clock. */
    private const val HOUR = 11

    /** Called when the reminders are turned on or off, and when the app starts. */
    @JvmStatic fun schedule(c: Context) {
        val work = WorkManager.getInstance(c.applicationContext)
        if (!AppContainer.of(c).settings.unlockReminders()) {
            work.cancelUniqueWork(WORK)
            return
        }
        val now = ZonedDateTime.now()
        val today = now.with(LocalTime.of(HOUR, 0))
        val next = if (today.isAfter(now)) today else today.plusDays(1)
        val request = PeriodicWorkRequest.Builder(UnlockWorker::class.java, 1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS).build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * Tells of the releases of the coins held that come tomorrow, and of today's when the phone was off the day
     * before; each once. Without the permission to notify nothing counts as told.
     */
    fun check(c: Context, today: LocalDate) {
        val held = DailySummary.held(c)?.quantities?.keys.orEmpty()
        if (held.isEmpty() || !DailySummary.permitted(c)) return
        val told = told(c)
        val coins = AppContainer.of(c).unlocks.state.value.base.coins.filter { it.id in held }
        val near = UnlockCalendar.coming(coins, today)
            .filter { !it.on.wholeMonth && it.on.day <= today.plusDays(1) && key(it) !in told }
        if (near.isEmpty()) return
        notify(c, near, today)
        // Days gone by are of no use any more.
        val kept = told.filter { it.substringAfter('|') >= today.toString() } + near.map(::key)
        prefs(c).edit().putStringSet(TOLD, kept.toSet()).apply()
    }

    /** Another account: which releases were told would tell what the last one had. */
    @JvmStatic fun forget(c: Context) = prefs(c).edit().clear().apply()

    private fun key(unlock: Unlock) = "${unlock.coin.id}|${unlock.on.day}"

    private fun prefs(c: Context) = c.getSharedPreferences("unlock_reminders", Context.MODE_PRIVATE)

    private fun told(c: Context): Set<String> = prefs(c).getStringSet(TOLD, null).orEmpty()

    private fun notify(c: Context, unlocks: List<Unlock>, today: LocalDate) {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            val channel = NotificationChannel(
                CHANNEL, Texts.get(c, R.string.unlocks), NotificationManager.IMPORTANCE_DEFAULT,
            )
            channel.description = Texts.get(c, R.string.unlocks_remind_note)
            manager.createNotificationChannel(channel)
        }
        val say = UnlockWords(c)
        val amounts = UnlockAmounts(c)
        val lines = unlocks.map { unlock ->
            val who = say.people(unlock.parts.flatMap { it.parties }.distinct())
            val left = say.left(unlock.on, today)
            val told = say.text(R.string.unlock_told, unlock.coin.name, left, amounts.many(unlock), who)
            if (unlock.relocked) "${Texts.sentence(told)} ${say.note(UnlockNote.RELOCKED)}" else told
        }
        val app = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(c, NOTIFICATION_ID, app, flags)
        // The lock screen does not say which coins the owner has.
        val lockScreen = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_coinfolio)
            .setContentTitle(Texts.get(c, R.string.app_name)).setContentText(Texts.get(c, R.string.unlocks)).build()
        val note = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_coinfolio)
            .setColor(VogueTheme.LIGHT.primary)
            .setContentTitle(Texts.get(c, R.string.unlocks))
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(lockScreen)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(c).notify(NOTIFICATION_ID, note)
        } catch (ignored: SecurityException) {
            // The permission was taken back a moment ago.
        }
    }

    class UnlockWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            val book = AppContainer.of(applicationContext).unlocks
            book.renewBase()
            check(applicationContext, book.today)
            return Result.success()
        }
    }
}
