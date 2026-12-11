package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.PagePart
import java.time.Duration
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * The history pages: the chart and refresh, and starting a damaged history again only after a yes. The question is
 * drawn by Compose (KitDialog) and read as a person sees it (UiDialogs).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryPageTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** The app's dialogs, in the theme's colours. */
    private val dialogs = AccountDialogs(activity, kit, motion) { false }
    private var uid: String? = "history-page-" + System.nanoTime()
    private var sameSession = true
    private var changes = 0
    private val charts = mutableListOf<String?>()
    private var refreshes = 0

    private val recorder = BalanceRecorder(activity, object : BalanceRecorder.Host {
        override fun uid() = uid
        override fun storeKey(uid: String) = uid
        override fun session() = BooleanSupplier { sameSession }
        override fun backups(): LocalBackups? = null
        override fun changed() { changes++ }
    })

    private val page = HistoryPage(activity, kit, object : HistoryPage.Host {
        override fun recorder() = recorder
        override fun asset(coin: String) = com.coinfolio.portfolio.domain.Portfolio.asset(coin)
        override fun session() = BooleanSupplier { sameSession }
        override fun history(coin: String?, after: List<HistoryStatus>, top: Int): PagePart {
            charts += coin
            return object : PagePart {
                @Composable override fun Content() = Column { for (lines in after) lines.Content() }
            }
        }

        override fun refresh() = HistoryStatus { false }.also {
            refreshes++
            it.note(PRICES, 12, 0)
        }
        override fun question() = dialogs.question()
    })

    @Before fun open() {
        AppLanguage.use(false)
        recorder.open(uid!!)
        diskRead()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * Waits until what the recorder read from the disk has reached it (the disk works one task at a time, in
     * order), so a read that ends late cannot undo a warning the test sets.
     */
    private fun diskRead() {
        val app = AppContainer.of(activity)
        var done = false
        app.historyDisk.submit(app.scope, { 0 }) { done = true }
        var waited = 0
        while (!done && waited++ < 500) {
            idle()
            Thread.sleep(10)
        }
        assertTrue("The disk answered", done)
    }

    /** The texts [content] shows, whether Views or Compose draw them (it is put on screen for that). */
    private fun texts(content: View) = UiNodes.texts(onScreen(content)).map { it.value }

    private fun shown(coin: String?) = LinearLayout(activity).also { it.addPart(page.part(coin)) }

    /** [content] on the screen, so its buttons (Views or Compose) are found as a screen reader finds them. */
    private fun onScreen(content: View): View {
        activity.setContentView(content)
        idle()
        return content
    }

    /** Taps the button a screen reader calls [description] in [content]. */
    private fun tap(content: View, description: String) {
        val button = UiNodes.find(onScreen(content), description)
        assertNotNull("«$description» is shown", button)
        assertTrue("«$description» handled the tap", button!!.click())
    }

    /** The page leaves the screen and what it left scheduled runs, so the next test starts clean. */
    @After fun settle() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
    }

    private fun warn(name: String, value: String?) = BalanceRecorder::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.set(recorder, value)

    /** The question shown last, once Compose has drawn its part of it. */
    private fun latest(): Dialog {
        idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** What [dialog] says: its title, its message and its buttons from the one that goes back. */
    private fun said(dialog: Dialog) = listOf(
        UiDialogs.title(dialog),
        UiDialogs.message(dialog),
        UiDialogs.negative(dialog).text,
        UiDialogs.positive(dialog).text,
    )

    /** The portfolio's history is damaged, and its page offers to start it again. */
    private fun damaged(): View {
        warn("historyWarning", "Файл истории повреждён")
        return shown(null)
    }

    /** Bitcoin's history is damaged, and its page offers to start it again. */
    private fun coinDamaged(): View {
        recorder.forAsset("bitcoin")
        diskRead()
        recorder.forAsset("bitcoin")!!.warning = "Файл истории повреждён"
        return shown("bitcoin")
    }

    @Test fun aHealthyHistoryShowsTheChartAndTheRefreshOnly() {
        val content = shown(null)
        assertEquals(listOf<String?>(null), charts)
        assertEquals(1, refreshes)
        assertEquals("The panel ends with the refresh", listOf(PRICES), texts(content))
        assertNull(UiNodes.find(onScreen(content), "Начать историю заново"))
        shown("bitcoin")
        assertEquals(listOf(null, "bitcoin"), charts)
    }

    @Test fun aDamagedPortfolioHistoryIsClearedAfterTheUserConfirms() {
        warn("historyWarning", "Файл истории повреждён")
        val content = shown(null)
        assertEquals(
            "The warning comes before the refresh",
            listOf("Ошибка локальной истории. Запись приостановлена.", "Начать историю заново", PRICES),
            texts(content))
        tap(content, "Начать историю заново")
        val question = latest()
        assertEquals("Начать историю заново?", UiDialogs.title(question))
        UiDialogs.positive(question).press()
        var waited = 0
        while (changes == 0 && waited++ < 500) {
            idle()
            Thread.sleep(10)
        }
        assertNull("The cleared history records again", recorder.warning())
    }

    @Test fun aCoinHistoryAsksWithTheCoinsNameAndIgnoresAnotherAccount() {
        recorder.forAsset("bitcoin")
        diskRead()
        recorder.forAsset("bitcoin")!!.warning = "Файл истории повреждён"
        val content = shown("bitcoin")
        assertEquals(
            listOf("Ошибка истории актива. Запись приостановлена.", "Начать историю актива заново", PRICES),
            texts(content))
        tap(content, "Начать историю актива заново")
        val question = latest()
        assertEquals(
            "История Bitcoin (BTC) будет удалена безвозвратно. Покупки, комиссии и остальные истории сохранятся.",
            UiDialogs.message(question))
        sameSession = false
        UiDialogs.positive(question).press()
        repeat(20) { idle(); Thread.sleep(5) }
        assertEquals("Nothing is cleared for another account", 0, changes)
        assertEquals("Файл истории повреждён", recorder.forAsset("bitcoin")!!.warning)
    }

    @Test fun eachQuestionSaysWhatIsLostAndCancelKeepsTheHistory() {
        tap(damaged(), "Начать историю заново")
        val portfolio = latest()
        assertEquals(listOf("Начать историю заново?", CLEAR_TEXT, "Отмена", "Начать заново"), said(portfolio))
        UiDialogs.negative(portfolio).press()
        idle()
        assertFalse(portfolio.isShowing)

        tap(coinDamaged(), "Начать историю актива заново")
        val coin = latest()
        assertEquals(listOf("Начать историю актива заново?", COIN_TEXT, "Отмена", "Начать заново"), said(coin))
        UiDialogs.negative(coin).press()
        repeat(20) { idle(); Thread.sleep(5) }
        assertFalse(coin.isShowing)

        assertEquals("«Отмена» clears nothing", 0, changes)
        assertEquals("Файл истории повреждён", recorder.warning())
        assertEquals("Файл истории повреждён", recorder.forAsset("bitcoin")!!.warning)
    }

    @Test fun theQuestionsAreDrawnByCompose() {
        tap(damaged(), "Начать историю заново")
        val portfolio = latest()
        tap(coinDamaged(), "Начать историю актива заново")

        val kinds = listOf(portfolio, latest()).map { it.javaClass.simpleName }
        assertEquals(listOf("KitDialog", "KitDialog"), kinds)
    }

    @Test fun theQuestionsAreAskedInEnglish() {
        AppLanguage.use(true)

        tap(damaged(), "Restart history")
        val portfolio = said(latest())
        dialogs.dismissAll()
        tap(coinDamaged(), "Restart asset history")
        val coin = said(latest())

        assertEquals(listOf("Restart history?", shownText(CLEAR_TEXT), "Cancel", "Restart"), portfolio)
        val lost = "History Bitcoin (BTC) will be deleted permanently. " +
            "Purchases, fees and other histories will be kept."
        assertEquals(listOf("Restart asset history?", lost, "Cancel", "Restart"), coin)
    }

    @Test fun withoutAnAccountACoinPageIsEmpty() {
        uid = null
        val content = shown("bitcoin")
        assertEquals(0, (content as ViewGroup).childCount)
        assertTrue(charts.isEmpty())
    }

    private companion object {
        /** What the refresh shows here: the quotes' status line («↻ Обновить цены и историю» is QuoteControls'). */
        const val PRICES = "Цены не загружены"
        const val CLEAR_TEXT =
            "Локальная история будет удалена безвозвратно. Покупки, комиссии и облачные данные сохранятся."
        const val COIN_TEXT =
            "История Bitcoin (BTC) будет удалена безвозвратно. Покупки, комиссии и остальные истории сохранятся."
    }
}
