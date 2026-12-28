package com.coinfolio.portfolio

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The reminder on the eve of an unlock: of which coins, how often, and what it says on a locked phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UnlockWorkTest {
    private val app = RuntimeEnvironment.getApplication()
    private val fixture = UnlockFixture(app)
    private val work get() = WorkManager.getInstance(app)
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val note: Notification? get() = shown.getNotification(UnlockWork.NOTIFICATION_ID)

    @Before fun start() {
        AppLanguage.use(false)
        fixture.install()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        hold("arbitrum", "bitcoin")
    }

    @After fun stop() {
        fixture.forget()
        UnlockWork.schedule(app)
        DailySummary.clear(app)
    }

    private fun hold(vararg coins: String) {
        val held = coins.map { DailySummary.Coin(it, it.uppercase(), 1.0, 1.0, 0.0, 1.0) }
        DailySummary.save(app, "uid-1", held, emptyMap(), false, 1_000L)
    }

    private fun check(day: String) = UnlockWork.check(app, LocalDate.parse(day))

    private fun text() = note?.extras?.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT)?.toString()
        ?.replace('\u00A0', ' ')

    private fun scheduled(): List<WorkInfo> =
        work.getWorkInfosForUniqueWork(UnlockWork.WORK).get().filter { !it.state.isFinished }

    @Test fun theEveOfAnUnlockIsToldOnce() {
        check("2027-01-14")
        assertNull("Two days before is too early", note)
        check("2027-01-15")
        assertEquals("Arbitrum: завтра разлок 92,6M ARB (команда, инвесторы)", text())
        app.getSystemService(NotificationManager::class.java).cancelAll()
        check("2027-01-15")
        check("2027-01-16")
        assertNull("Told already", note)
        check("2027-02-16")
        assertEquals("The phone was off the day before", "Arbitrum: сегодня разлок 92,6M ARB (команда, инвесторы)",
            text())
    }

    @Test fun onlyTheCoinsHeldAndDaysThatAreNamedAreTold() {
        check("2027-01-04")
        assertNull("XRP is not held", note)
        hold("berachain-bera", "celestia")
        check("2027-01-31")
        assertNull("A month is no day, and what is released every day is no news", note)
        hold("ripple", "arbitrum")
        check("2027-01-31")
        val told = "XRP: завтра разлок 1B XRP (компания). Обычно большую часть этой суммы снова закрывают, " +
            "поэтому в обращение попадает меньше."
        assertEquals(told, text())
    }

    @Test fun withoutThePermissionNothingCountsAsTold() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        check("2027-01-15")
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertNull(note)
        check("2027-01-15")
        assertEquals("Arbitrum: завтра разлок 92,6M ARB (команда, инвесторы)", text())
    }

    @Test fun aLockedPhoneDoesNotNameTheCoins() {
        AppLanguage.use(true)
        check("2027-01-15")
        assertEquals("Arbitrum: 92.6M ARB unlock tomorrow (team, investors)", text())
        assertEquals(Notification.VISIBILITY_PRIVATE, note?.visibility)
        val public = note?.publicVersion?.extras
        assertEquals("Token unlocks", public?.getCharSequence(Notification.EXTRA_TEXT).toString())
        AppLanguage.use(false)
    }

    @Test fun thePhoneLooksOnceADayWhileTheUserWantsIt() {
        UnlockWork.schedule(app)
        assertEquals(emptyList<WorkInfo>(), scheduled())
        AppContainer.of(app).settings.setUnlockReminders(true)
        UnlockWork.schedule(app)
        UnlockWork.schedule(app)
        assertEquals(1, scheduled().size)
        AppContainer.of(app).settings.setUnlockReminders(false)
        UnlockWork.schedule(app)
        assertEquals(emptyList<WorkInfo>(), scheduled())
    }

    @Test fun theSiteIsAskedForTheWholeCalendarBeforeEachLook() {
        val worker = TestListenableWorkerBuilder.from(app, UnlockWork.UnlockWorker::class.java).build()
        assertEquals(ListenableWorker.Result.success(), runBlocking { (worker as UnlockWork.UnlockWorker).doWork() })
        assertEquals(listOf<Any>("site"), fixture.asked)
        assertFalse("No price is needed for it", fixture.asked.any { it is Set<*> })
    }
}
