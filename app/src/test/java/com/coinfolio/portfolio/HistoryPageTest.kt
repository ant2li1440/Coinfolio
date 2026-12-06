package com.coinfolio.portfolio

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import java.util.function.BooleanSupplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/** The history pages: the chart and refresh, and starting a damaged history again only after a yes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryPageTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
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

    private val page = HistoryPage(kit, object : HistoryPage.Host {
        override fun recorder() = recorder
        override fun asset(coin: String) = com.coinfolio.portfolio.domain.Portfolio.asset(coin)
        override fun session() = BooleanSupplier { sameSession }
        override fun addChart(panel: LinearLayout, coin: String?) { charts += coin }
        override fun addRefresh(panel: LinearLayout) { refreshes++ }
        override fun dialog() = AlertDialog.Builder(activity)
    })

    @Before fun open() {
        I18n.use(false)
        recorder.open(uid!!)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun views(v: View, out: MutableList<View> = mutableListOf()): MutableList<View> {
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out)
        return out
    }

    private fun texts(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun shown(coin: String?) = LinearLayout(activity).also { page.render(it, coin) }

    private fun warn(name: String, value: String?) = BalanceRecorder::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.set(recorder, value)

    private fun latest() = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog

    @Test fun aHealthyHistoryShowsTheChartAndTheRefreshOnly() {
        val content = shown(null)
        assertEquals(listOf<String?>(null), charts)
        assertEquals(1, refreshes)
        assertFalse(texts(content).contains("Начать историю заново"))
        shown("bitcoin")
        assertEquals(listOf(null, "bitcoin"), charts)
    }

    @Test fun aDamagedPortfolioHistoryIsClearedAfterTheUserConfirms() {
        warn("historyWarning", "Файл истории повреждён")
        val content = shown(null)
        assertTrue(texts(content).contains("Ошибка локальной истории. Запись приостановлена."))
        views(content).first { it is TextView && it.text.toString() == "Начать историю заново" }.performClick()
        val question = latest()
        assertEquals("Начать историю заново?", shadowOf(question).title.toString())
        question.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        var waited = 0
        while (changes == 0 && waited++ < 500) {
            idle()
            Thread.sleep(10)
        }
        assertNull("The cleared history records again", recorder.warning())
    }

    @Test fun aCoinHistoryAsksWithTheCoinsNameAndIgnoresAnotherAccount() {
        recorder.forAsset("bitcoin")!!.warning = "Файл истории повреждён"
        val content = shown("bitcoin")
        assertTrue(texts(content).contains("Ошибка истории актива. Запись приостановлена."))
        views(content).first { it is TextView && it.text.toString() == "Начать историю актива заново" }
            .performClick()
        val question = latest()
        assertEquals(
            "История Bitcoin (BTC) будет удалена безвозвратно. Покупки, комиссии и остальные истории сохранятся.",
            shadowOf(question).message.toString())
        sameSession = false
        question.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        repeat(20) { idle(); Thread.sleep(5) }
        assertEquals("Nothing is cleared for another account", 0, changes)
        assertEquals("Файл истории повреждён", recorder.forAsset("bitcoin")!!.warning)
    }

    @Test fun withoutAnAccountACoinPageIsEmpty() {
        uid = null
        val content = shown("bitcoin")
        assertEquals(0, (content as ViewGroup).childCount)
        assertTrue(charts.isEmpty())
    }
}
