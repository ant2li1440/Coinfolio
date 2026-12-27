package com.coinfolio.portfolio

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import com.coinfolio.portfolio.ui.insights.InsightsColors
import com.coinfolio.portfolio.ui.insights.TodayState
import com.coinfolio.portfolio.ui.insights.moverLines
import com.coinfolio.portfolio.ui.kit.PagePart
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
import org.robolectric.annotation.Config

/**
 * «Сегодня» and «Анализ портфеля» draw what Insights calculated, and hide amounts when asked.
 * The page is read the way a screen reader would see it, whether it is built from Views or Compose.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InsightsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private var hidden = false

    /** What is hidden with the amounts: the percents too, unless the eye is set to leave them (null: as they are). */
    private var percentsHidden: Boolean? = null
    private val opened = mutableListOf<String>()
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val screen = InsightsScreen(kit, motion, object : InsightsScreen.Host {
        override fun amountsHidden() = hidden
        override fun percentsHidden() = percentsHidden ?: hidden
        override fun assetName(coin: String) = if (coin == "bitcoin") "Bitcoin" else "Ethereum"
        override fun openAsset(coin: String) {
            opened += coin
        }
    })

    @Before fun russian() = AppLanguage.use(false)

    /**
     * Lets Compose finish what the test started (a tapped row's press animation), then closes the
     * activity. Work left pending here kept every later Compose test in this JVM from getting idle.
     */
    @After fun close() {
        compose.waitForIdleIfShown()
        AppLanguage.use(false)
        controller.pause().stop().destroy()
    }

    /** A fresh page on screen, so Compose content is laid out as in the app. */
    private fun page() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        activity.setContentView(this)
    }

    /** Puts [part] on [page] in a Compose view of its own, as wide as the page. */
    private fun show(page: LinearLayout, part: PagePart) =
        page.addView(ComposeView(activity).apply { setContent { part.Content() } }, LinearLayout.LayoutParams(-1, -2))

    private fun composed(v: View): Boolean = v is ComposeView || v is ViewGroup && (0 until v.childCount).any {
        composed(v.getChildAt(it))
    }

    /** Every text on the page, top to bottom. */
    private fun texts(page: View): List<String> {
        val out = mutableListOf<String>()
        fun walk(v: View) {
            if (v is TextView) out += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(page)
        if (composed(page)) {
            val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), true)
            for (node in nodes.fetchSemanticsNodes()) out += node.config[SemanticsProperties.Text].map { it.text }
        }
        return out
    }

    /** Every content description on the page (rows, the risk scale), top to bottom. */
    private fun descriptions(page: View): List<String> {
        val out = mutableListOf<String>()
        fun walk(v: View) {
            v.contentDescription?.let { out += it.toString() }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(page)
        if (composed(page)) {
            val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription), true)
            for (node in nodes.fetchSemanticsNodes()) out += node.config[SemanticsProperties.ContentDescription]
        }
        return out
    }

    /** Taps the [index]-th mover row, found by what a screen reader announces. */
    private fun tapMover(page: View, index: Int) {
        if (composed(page)) {
            compose.onAllNodes(hasContentDescription("Открыть монету", substring = true))[index].performClick()
            return
        }
        val rows = mutableListOf<View>()
        fun walk(v: View) {
            if (v.contentDescription?.toString()?.endsWith("Открыть монету") == true) rows += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(page)
        rows[index].performClick()
    }

    private fun coin(id: String, symbol: String, change: Double, percent: Double) =
        Insights.Coin(id, symbol, 1000.0, 900.0, 100.0, change, percent)

    private fun twoMovers() = Insights.Today(
        -150.0,
        -1.5,
        listOf(coin("bitcoin", "BTC", -200.0, -2.0), coin("ethereum", "ETH", 50.0, 1.0)),
    )

    /** A report as Insights.analyze writes it: its risk named in the language the app shows. */
    private fun report() = Insights.Report(
        64,
        Texts.get(activity, R.string.moderate),
        false,
        listOf(
            Insights.Paragraph("Структура", "Биткоин — 60% портфеля.", 0),
            Insights.Paragraph("", "Это не инвестиционная рекомендация.", 0),
        ),
    )

    private fun hasCyrillic(text: String) = text.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }

    @Test fun beforeYesterdaysPricesThePageWaits() {
        val page = page()
        show(page, screen.today(null, 2))
        assertEquals(listOf("Ждём вчерашние котировки. Потяните главный экран вниз, чтобы обновить цены."), texts(page))
    }

    @Test fun todayShowsTheChangeTheMoversAndTheCoinsWithoutAPrice() {
        val page = page()
        show(page, screen.today(twoMovers(), 3))
        val shown = texts(page)
        assertEquals("ИЗМЕНЕНИЕ ЗА 24 ЧАСА", shown.first())
        assertTrue(shown.contains(Formats.signedMoney(-150.0)))
        assertTrue(shown.contains(Formats.signedPercent(-1.5) + " к стоимости сутки назад"))
        assertTrue(shown.contains(Insights.todayStory(activity, twoMovers())))
        assertTrue(shown.containsAll(listOf("BTC", "Bitcoin", "ETH", "Ethereum", Formats.signedMoney(50.0))))
        assertTrue(shown.contains("цена " + Formats.signedPercent(1.0)))
        assertTrue(shown.last().endsWith("Без вчерашней цены: 1 монета."))
        // A mover row opens its coin.
        tapMover(page, 1)
        assertEquals(listOf("ethereum"), opened)
    }

    @Test fun aMoverRowIsAnnouncedAsOneSentence() {
        val page = page()
        show(page, screen.today(twoMovers(), 2))
        val rows = descriptions(page).filter { it.endsWith("Открыть монету") }
        fun row(name: String, money: Double, percent: Double) =
            name + ": " + Formats.signedMoney(money) + ", цена " + Formats.signedPercent(percent) + ". Открыть монету"
        assertEquals(listOf(row("Bitcoin", -200.0, -2.0), row("Ethereum", 50.0, 1.0)), rows)
        // Every coin has yesterday's price: no count of missing ones.
        assertFalse(texts(page).last().contains("Без вчерашней цены"))
    }

    @Test fun hiddenAmountsHideTheDaysMoney() {
        hidden = true
        val page = page()
        show(page, screen.today(Insights.Today(-150.0, -1.5, listOf(coin("bitcoin", "BTC", -200.0, -2.0))), 1))
        val shown = texts(page)
        assertFalse(shown.contains(Formats.signedMoney(-150.0)))
        assertFalse(shown.contains(Formats.signedMoney(-200.0)))
        assertTrue(shown.contains(InsightsScreen.PRIVATE_VALUE))
        assertTrue(shown.contains("цена " + InsightsScreen.PRIVATE_VALUE))
    }

    /** With the percents left the day keeps them, and the moves keep their colours. */
    @Test fun hiddenAmountsCanLeaveTheDaysPercents() {
        hidden = true
        percentsHidden = false
        val page = page()
        show(page, screen.today(twoMovers(), 3))
        val shown = texts(page)
        assertTrue(shown.toString(), shown.contains("цена " + Formats.signedPercent(-2.0)))
        assertFalse(shown.toString(), shown.contains(Formats.signedMoney(-200.0)))
        val colors = InsightsColors.from(AuroraTheme.palette(activity))
        for ((percents, tones) in mapOf(
            false to listOf(colors.negative, colors.positive), true to listOf(colors.muted, colors.muted),
        )) {
            val lines = moverLines(activity, TodayState(twoMovers(), 3, true, percents), colors) { it }
            assertEquals(tones, lines.map { it.tone })
        }
    }

    @Test fun todayIsShownInEnglish() {
        AppLanguage.use(true)
        val page = page()
        show(page, screen.today(twoMovers(), 3))
        val shown = texts(page)
        assertTrue(shown.toString(), shown.none(::hasCyrillic))
        assertEquals("CHANGE IN 24 HOURS", shown.first())
        val read = descriptions(page)
        assertEquals(2, read.size)
        assertTrue("A screen reader hears English: $read", read.none(::hasCyrillic))
        assertTrue(read.toString(), read.all { it.endsWith(". Open coin") })
    }

    @Test fun analysisShowsTheScoreAndEveryParagraph() {
        val page = page()
        show(page, screen.analysis(report(), false))
        val shown = texts(page)
        assertEquals("СОСТАВЛЕНО ПО ВАШИМ ДАННЫМ", shown.first())
        assertTrue(shown.contains("64 / 100"))
        assertTrue(shown.contains("Профиль риска: умеренный"))
        assertTrue(shown.containsAll(listOf("консервативный", "агрессивный")))
        assertTrue(shown.contains("Структура"))
        assertTrue(shown.contains("Биткоин — 60% портфеля."))
        assertEquals("Это не инвестиционная рекомендация.", shown.last())
        assertTrue(descriptions(page).contains("Риск 64 из 100"))
    }

    @Test fun analysisIsShownInEnglish() {
        AppLanguage.use(true)
        val page = page()
        show(page, screen.analysis(report(), false))
        val shown = texts(page)
        assertTrue(shown.contains("Risk profile: moderate"))
        assertTrue(shown.containsAll(listOf("conservative", "aggressive")))
        assertFalse(hasCyrillic(shown.first()))
        assertEquals(listOf("Risk 64 of 100"), descriptions(page))
    }
}
