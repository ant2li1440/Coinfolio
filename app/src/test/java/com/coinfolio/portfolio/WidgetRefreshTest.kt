package com.coinfolio.portfolio

import android.appwidget.AppWidgetManager
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.firebase.FirebaseApp
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * The widget's numbers are refreshed in the background by WorkManager alone: hourly while a widget is on the home
 * screen, only with a network and a battery that is not low; the system is not asked to wake the app for it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WidgetRefreshTest {
    private val app = RuntimeEnvironment.getApplication()
    private val work get() = WorkManager.getInstance(app)
    private val widgets get() = shadowOf(AppWidgetManager.getInstance(app))

    /** WorkManager outlives a test's application, so a refresh left by an earlier test is cancelled and forgotten. */
    @Before fun noRefreshYet() {
        work.cancelUniqueWork(DailySummary.WORK_WIDGET).result.get()
        work.pruneWork().result.get()
    }

    private fun all(): List<WorkInfo> = work.getWorkInfosForUniqueWork(DailySummary.WORK_WIDGET).get()

    /** The refreshes that will still run. */
    private fun refreshes() = all().filter { !it.state.isFinished }

    private fun placeAWidget() = widgets.createWidget(PortfolioWidget::class.java, R.layout.widget_portfolio)

    @Test fun withoutAWidgetNothingIsRefreshedInTheBackground() {
        DailySummary.scheduleWidget(app)
        assertEquals(emptyList<WorkInfo>(), refreshes())
    }

    @Test fun aWidgetIsRefreshedHourlyWithANetworkAndABatteryThatIsNotLow() {
        placeAWidget()
        val refresh = refreshes().single()
        val every = refresh.periodicityInfo!!.repeatIntervalMillis
        assertEquals(TimeUnit.HOURS.toMillis(1), every)
        assertTrue("WorkManager's least interval", every >= TimeUnit.MINUTES.toMillis(15))
        assertEquals(NetworkType.CONNECTED, refresh.constraints.requiredNetworkType)
        assertTrue(refresh.constraints.requiresBatteryNotLow())
    }

    @Test fun anotherWidgetOrUpdateKeepsTheRefreshThatIsScheduled() {
        placeAWidget()
        val first = refreshes().single().id
        placeAWidget()
        DailySummary.scheduleWidget(app)
        assertEquals(first, refreshes().single().id)
    }

    @Test fun theLastWidgetRemovedStopsTheRefresh() {
        val widget = placeAWidget()
        widgets.getAppWidgetProviderFor(widget).onDisabled(app)
        assertEquals(listOf(WorkInfo.State.CANCELLED), all().map { it.state })
    }

    /** A widget placed before this version: the app's start schedules its refresh. */
    @Config(qualifiers = "w393dp-h852dp-xxhdpi")
    @Test
    fun theAppsStartRefreshesAWidgetPlacedBefore() {
        placeAWidget()
        work.cancelUniqueWork(DailySummary.WORK_WIDGET).result.get()
        assertEquals(emptyList<WorkInfo>(), refreshes())
        if (FirebaseApp.getApps(app).isEmpty()) FirebaseApp.initializeApp(app)
        AppLanguage.use(false)
        AuroraTheme.setMode(app, "light")
        OfflineQuotes.install(app)
        val screen = Robolectric.buildActivity(MainActivity::class.java).create()
        try {
            assertEquals(1, refreshes().size)
        } finally {
            screen.destroy()
        }
    }

    @Test fun theSystemIsNotAskedToWakeTheAppForTheWidget() {
        val info = app.resources.getXml(R.xml.portfolio_widget_info)
        while (info.next() != XmlPullParser.START_TAG) continue
        assertEquals("appwidget-provider", info.name)
        assertEquals(0, info.getAttributeIntValue(ANDROID, "updatePeriodMillis", -1))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
