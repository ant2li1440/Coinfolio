package com.coinfolio.portfolio

import android.app.Dialog
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.coinfolio.portfolio.data.alerts.AlertBook
import com.coinfolio.portfolio.data.alerts.AlertKind
import com.coinfolio.portfolio.data.alerts.PriceAlert
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The alert forms: a coin's alert set in the display currency with its ticker, a drawdown from the portfolio last
 * shown, the list where a tap removes an alert; a level that is not a positive number keeps the form open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlertFormsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private var asked = 0
    private val forms = AlertForms(activity, { kit.formLook() }, object : AlertForms.Host {
        override fun question(): KitDialog.Builder = shower.question()
        override fun showForm(dialog: Dialog) = shower.showForm(dialog)
        override fun askNotifications() {
            asked++
        }
    })
    private val book get() = AppContainer.of(activity).alerts
    private val work get() = WorkManager.getInstance(activity)

    @Before fun russian() {
        AppLanguage.use(false)
        Formats.currency = "EUR"
        Formats.rates = mapOf("EUR" to 0.8)
        work.cancelUniqueWork(PriceAlertWork.WORK).result.get()
        work.pruneWork().result.get()
    }

    @After fun close() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        Formats.currency = "USD"
        Formats.rates = emptyMap()
        controller.pause().stop().destroy()
    }

    private fun shown() {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    private fun latest(): Dialog = requireNotNull(ShadowDialog.getLatestDialog())

    private fun view() = latest().window!!.decorView

    private fun press(description: String) {
        assertTrue(description, requireNotNull(UiNodes.find(view(), description)) { description }.click())
        shown()
    }

    /** Whether the open form says [text] (its notes and lines are drawn by Compose). */
    private fun says(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun scheduled(): List<WorkInfo> =
        work.getWorkInfosForUniqueWork(PriceAlertWork.WORK).get().filter { !it.state.isFinished }

    @Test fun aCoinsAlertIsSetInTheDisplayCurrencyWithItsTickerAndChecksStart() {
        forms.showCoin("bitcoin", "BTC", 70_000.0)
        shown()
        val form = latest()
        assertEquals("Алерт на BTC", UiDialogs.title(form))
        press("Условие: Ниже")
        UiFields.all(view()).single().type("50000.5")

        UiDialogs.positive(form).press()
        shown()

        assertEquals(
            listOf(PriceAlert("1", AlertKind.PRICE_BELOW, "bitcoin", 50_000.5, "EUR", book.alerts()[0].createdAt,
                symbol = "BTC")),
            book.alerts(),
        )
        assertTrue(!form.isShowing)
        assertEquals(1, scheduled().size)
        assertEquals("the permission is asked for", 1, asked)
    }

    @Test fun aMoveOfTheDayIsSetInPercent() {
        forms.showCoin("ethereum", "ETH", null)
        shown()
        press("Условие: Изменение за 24 ч")
        UiFields.all(view()).single().type("7.5")
        UiDialogs.positive(latest()).press()
        shown()

        val alert = book.alerts().single()
        assertEquals(AlertKind.DAY_MOVE, alert.kind)
        assertEquals(7.5, alert.threshold, 0.0)
        assertEquals("USD", alert.currency)
    }

    @Test fun aLevelThatIsNotAPositiveNumberKeepsTheFormOpenAndSaysSo() {
        forms.showCoin("bitcoin", "BTC", 70_000.0)
        shown()
        val form = latest()
        val wrong = Texts.get(activity, R.string.alert_level_wrong)
        // The decimal field takes digits and one point only, so a minus or a word cannot be typed.
        for (typed in listOf("", "0", "0.0", ".")) {
            UiFields.all(view()).single().type(typed)
            UiDialogs.positive(form).press()
            shown()
            assertTrue(typed, form.isShowing)
            assertTrue(typed, says(wrong))
        }
        assertEquals(emptyList<PriceAlert>(), book.alerts())
        assertEquals(emptyList<WorkInfo>(), scheduled())
    }

    @Test fun noMoreThanTheMostAlertsAreSetAndTheFormSaysSo() {
        repeat(AlertBook.MAX_ALERTS) {
            book.add(AlertBook.Draft(AlertKind.PRICE_ABOVE, "bitcoin", 1.0 + it, "USD"), 1L, null)
        }
        forms.showCoin("bitcoin", "BTC", null)
        shown()
        UiFields.all(view()).single().type("5")
        UiDialogs.positive(latest()).press()
        shown()

        assertTrue(latest().isShowing)
        assertTrue(says(Texts.get(activity, R.string.alerts_too_many)))
        assertEquals(AlertBook.MAX_ALERTS, book.alerts().size)
    }

    /** The drawdown starts from the value of the portfolio the app showed last: half a bitcoin at 60 000. */
    @Test fun aDrawdownIsSetFromTheListAndATapRemovesAnAlert() {
        DailySummary.save(activity, "uid", listOf(DailySummary.Coin("bitcoin", "BTC", 0.5, 25_000.0, 0.0, 60_000.0)),
            emptyMap(), false, 1L)
        forms.showList()
        shown()
        assertTrue(says(Texts.get(activity, R.string.alerts_none)))
        val empty = latest()
        press(Texts.get(activity, R.string.alert_drawdown_add))
        assertFalse(empty.isShowing)
        UiFields.all(view()).single().type("15")
        UiDialogs.positive(latest()).press()
        shown()

        val drawdown = book.alerts().single()
        assertEquals(AlertKind.DRAWDOWN, drawdown.kind)
        assertEquals(30_000.0, drawdown.peak)
        assertEquals(mapOf("bitcoin" to 0.5), drawdown.held)
        assertEquals(1, scheduled().size)

        forms.showList()
        shown()
        val row = Texts.get(activity, R.string.alert_drawdown_row, Formats.percent(15.0))
        val list = latest()
        press(row)
        assertFalse(list.isShowing)
        assertEquals(Texts.get(activity, R.string.alert_remove), UiDialogs.title(latest()))
        UiDialogs.positive(latest()).press()
        shown()

        assertEquals(emptyList<PriceAlert>(), book.alerts())
        assertEquals(emptyList<WorkInfo>(), scheduled())
        // Back to the list, now empty.
        assertTrue(says(Texts.get(activity, R.string.alerts_none)))
    }

    @Test fun theListSaysWhenNotificationsAreOffAndWhatEachAlertIs() {
        shadowOf(activity.application).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        book.add(AlertBook.Draft(AlertKind.PRICE_ABOVE, "bitcoin", 100_000.0, "USD", "BTC"), 1L, null)
        book.add(AlertBook.Draft(AlertKind.DAY_MOVE, "solana", 10.0, "USD"), 1L, null)

        forms.showList()
        shown()

        assertTrue(says(Texts.get(activity, R.string.alerts_not_permitted)))
        assertFalse(says(Texts.get(activity, R.string.alerts_none)))
        assertEquals(
            listOf(
                Texts.get(activity, R.string.alert_price_above, "BTC", Formats.unitPriceIn(100_000.0, "USD")),
                Texts.get(activity, R.string.alert_move_row, "solana", Formats.percent(10.0)),
            ),
            book.alerts().map(forms::describe),
        )
        for (alert in book.alerts()) assertTrue(forms.describe(alert), says(forms.describe(alert)))
    }

    /** «Уведомления» with the alert forms (as in the app) opens the list by «Алерты»; without them there is no row. */
    @Test fun notificationsOpenTheListOfAlerts() {
        fun settings(alerts: AlertForms?) = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
            override fun settings() = SettingsViewModel(AppContainer.of(activity).settings)
            override fun question(): KitDialog.Builder = shower.question()
            override fun show(dialog: Dialog) = shower.show(dialog)
            override fun render() = Unit
            override fun recreate() = Unit
            override fun requestNotifications() = Unit
            override fun setAppearance(mode: String) = Unit
            override fun setDisplayCurrency(code: String) = Unit
            override fun formatChanged() = Unit
            override fun versionName() = "9.9.9"
            override fun alerts() = alerts
        })
        val title = Texts.get(activity, R.string.alerts_channel)

        settings(null).showNotifications()
        shown()
        assertEquals(null, UiNodes.find(view(), title))
        shower.dismissAll()

        settings(forms).showNotifications()
        shown()
        val notifications = latest()
        press(title)

        assertFalse(notifications.isShowing)
        assertEquals(title, UiDialogs.title(latest()))
        assertTrue(says(Texts.get(activity, R.string.alerts_none)))
    }
}
