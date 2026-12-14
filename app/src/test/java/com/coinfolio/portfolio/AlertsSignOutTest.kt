package com.coinfolio.portfolio

import androidx.work.WorkManager
import com.coinfolio.portfolio.data.PreferenceText
import com.coinfolio.portfolio.data.alerts.AlertBook
import com.coinfolio.portfolio.data.alerts.AlertKind
import com.coinfolio.portfolio.data.alerts.PriceAlert
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The alerts set on this phone belong to the account signed in: signing out forgets them and stops their checks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlertsSignOutTest {
    private lateinit var controller: ActivityController<MainActivity>

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        OfflineQuotes.install(app)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    }

    @After fun stop() {
        controller.pause().stop().destroy()
    }

    @Test fun signingOutForgetsTheAlertsAndStopsTheirChecks() {
        val activity = controller.get()
        val alerts = AppContainer.of(activity).alerts
        alerts.add(AlertBook.Draft(AlertKind.PRICE_ABOVE, "bitcoin", 100_000.0, "USD", "BTC"), 1L, null)
        PriceAlertWork.schedule(activity)
        assertEquals(1, keptOnThePhone().size)
        assertEquals(1, checks().size)
        activity.account.activeUid = "alert-user"

        activity.switcher.switchAccount(null as FirebaseUser?)

        assertEquals(emptyList<PriceAlert>(), alerts.alerts())
        assertEquals(emptyList<PriceAlert>(), keptOnThePhone())
        assertTrue(checks().isEmpty())
    }

    /** The checks that will still run. */
    private fun checks() = WorkManager.getInstance(controller.get()).getWorkInfosForUniqueWork(PriceAlertWork.WORK)
        .get().filter { !it.state.isFinished }

    /** What a new book reads from the text kept on the phone. */
    private fun keptOnThePhone() = AlertBook(PreferenceText(controller.get(), "coinfolio_alerts_v1", "book")).alerts()
}
