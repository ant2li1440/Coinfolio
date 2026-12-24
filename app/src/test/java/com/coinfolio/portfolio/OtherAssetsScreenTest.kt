package com.coinfolio.portfolio

import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.domain.PortfolioAnalytics
import java.util.function.BooleanSupplier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** «Другие активы»: the home row, the page with the total, and the form that saves an asset. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OtherAssetsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private var hidden = false
    private var ready = true
    private var assets = listOf<Portfolio.OtherAsset>()
    private var snapshot: PortfolioAnalytics.Snapshot? = null

    /** What the exchanges counted in the portfolio hold, in USD. */
    private var exchanges = 0.0
    private val saved = mutableListOf<Portfolio.OtherAsset>()
    private var opened = 0
    private var shownForm: Dialog? = null
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { hidden }
        .apply { setPalette(AuroraTheme.palette(activity)) }

    /** Shows the form as the app does (HomeGraph): styled, and with what Compose needs in a dialog. */
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val screen = OtherAssetsScreen(activity, kit, motion, object : OtherAssetsScreen.Host {
        override fun amountsHidden() = hidden
        override fun ledgerReady() = ready
        override fun otherAssets() = assets
        override fun snapshot(): PortfolioAnalytics.Snapshot? = snapshot
        override fun exchangesValue() = exchanges
        override fun asset(coin: String): Portfolio.Asset = Portfolio.asset(coin)
        override fun openOperations(coin: String) = Unit
        override fun openOtherAssets() {
            opened++
        }
        override fun render() = Unit
        override fun canEdit() = true
        override fun session() = BooleanSupplier { true }
        override fun save(asset: Portfolio.OtherAsset) {
            saved += asset
        }
        override fun delete(id: String) = Unit
        override fun question(): KitDialog.Builder = shower.question()
        override fun showForm(dialog: Dialog) {
            shownForm = dialog
            shower.showForm(dialog)
        }
    })

    @Before fun russian() {
        AppLanguage.use(false)
        Formats.currency = "USD"
        Formats.rates = emptyMap()
    }

    /** Lets Compose finish what the test started, then closes the activity (see InsightsScreenTest). */
    @After fun close() {
        shower.dismissAll()
        compose.waitForIdleIfShown()
        AppLanguage.use(false)
        Formats.rates = emptyMap()
        controller.pause().stop().destroy()
    }

    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    /**
     * Runs what is due and lets Compose show the form's last change: one form drawn by Compose shows it on its next
     * frame, which the test's own clock gives, the change sent to it first (see QuoteControlsTest.onScreen).
     */
    private fun shown() {
        idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
    }

    /** The page on screen, drawn as ScreenRenderer does it. */
    private fun page() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        activity.setContentView(this)
        addPart(screen.part())
    }

    private fun composed(v: View): Boolean = v is AbstractComposeView || v is ViewGroup && (0 until v.childCount).any {
        composed(v.getChildAt(it))
    }

    /** Every text on [v], top to bottom, from Views or from Compose. */
    private fun texts(v: View): List<String> {
        val out = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView) out += view.text.toString()
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        if (composed(v)) {
            val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), true)
            for (node in nodes.fetchSemanticsNodes()) out += node.config[SemanticsProperties.Text].map { it.text }
        }
        return out
    }

    /** Every content description on [v], top to bottom. */
    private fun descriptions(v: View): List<String> {
        val out = mutableListOf<String>()
        fun walk(view: View) {
            view.contentDescription?.let { out += it.toString() }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        if (composed(v)) {
            val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription), true)
            for (node in nodes.fetchSemanticsNodes()) out += node.config[SemanticsProperties.ContentDescription]
        }
        return out
    }

    /** Taps what shows [text] (a button), as a finger would. */
    private fun tapText(page: View, text: String) {
        if (composed(page)) {
            compose.onNode(hasText(text)).performClick()
            return
        }
        fun find(v: View): View? = when {
            v is TextView && v.text.toString() == text -> v
            v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        find(page)!!.performClick()
    }

    /** Taps the row a screen reader announces as [description]. */
    private fun tapRow(page: View, description: String) {
        if (composed(page)) {
            compose.onNode(hasContentDescription(description)).performClick()
            return
        }
        fun find(v: View): View? = when {
            v.contentDescription?.toString() == description -> v
            v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        find(page)!!.performClick()
    }

    /** The form's text fields: the name, then the value. */
    private fun fields(v: View): List<UiFields.Field> = UiFields.all(v)

    private fun twoAssets() = listOf(
        Portfolio.OtherAsset("cash", "Наличные", 1500.0, "USD"),
        Portfolio.OtherAsset("box", "Сейф", 500.0, "USD"),
    )

    /** Half a bitcoin bought at 60 000, priced at 68 400: worth 34 200. */
    private fun coins() = PortfolioAnalytics.calculate(
        Portfolio.holdings(listOf(Portfolio.Purchase("p1", "bitcoin", .5, 60000.0, "2025-10-01", 30000.0))),
        mapOf("bitcoin" to 68400.0),
        emptyMap(),
    )

    private fun hasCyrillic(text: String) = text.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }

    /** The home row on screen, drawn as the page draws it: Compose draws its text only there. */
    private fun home(): View = partsView(activity, listOfNotNull(screen.entry())).also { activity.setContentView(it) }

    /** The first asset is added where a coin is (the page the «+» opens): with none, the home page has no row. */
    @Test fun withoutAssetsTheHomePageHasNoRow() {
        assertNull(screen.entry())
        assertEquals(emptyList<String>(), texts(home()))
    }

    @Test fun withAssetsTheHomeRowOpensTheirPage() {
        assets = twoAssets()
        val home = home()
        assertTrue(texts(home).contains("Другие активы"))
        tapRow(home, "Другие активы: " + Formats.money(2000.0) + ". Открыть")
        assertEquals(1, opened)
    }

    @Test fun theHomeRowIsAnnouncedAsOneSentenceInEitherLanguage() {
        assets = twoAssets()
        assertEquals(listOf("Другие активы: " + Formats.money(2000.0) + ". Открыть"), descriptions(home()))
        hidden = true
        assertEquals(listOf("Другие активы: ${OtherAssetsScreen.PRIVATE_VALUE}. Открыть"), descriptions(home()))
        hidden = false
        AppLanguage.use(true)
        assertEquals(listOf("Other assets: " + Formats.money(2000.0) + ". Open"), descriptions(home()))
        tapRow(home(), "Other assets: " + Formats.money(2000.0) + ". Open")
        assertEquals(1, opened)
    }

    /**
     * With the largest system type on a narrow phone no word of the home row breaks, in either language: a long
     * amount («курс не загружен», «Добавить») goes under the title instead of squeezing it. Text is measured as
     * drawn (NATIVE): otherwise Robolectric gives each letter a pixel and every word fits.
     */
    @Config(sdk = [ANDROID_14], fontScale = LARGEST_TYPE, qualifiers = "w320dp-h640dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun withTheLargestTypeNoWordOfTheHomeRowBreaks() {
        val rouble = Portfolio.OtherAsset("deposit", "Вклад", 100000.0, "RUB")
        val broken = mutableListOf<String>()
        for (english in listOf(false, true)) {
            AppLanguage.use(english)
            for (state in listOf(emptyList(), twoAssets(), twoAssets() + rouble)) {
                assets = state
                home()
                broken += brokenTexts()
            }
        }
        assertEquals("Words broken across lines", emptyList<String>(), broken)
    }

    /** Each text Compose shows that breaks a word across its lines, as its lines joined by « | ». */
    private fun brokenTexts(): List<String> {
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), true)
        val laid = mutableListOf<TextLayoutResult>()
        for (node in texts.fetchSemanticsNodes()) node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(laid)
        return laid.map { text ->
            (0 until text.lineCount).map { text.layoutInput.text.substring(text.getLineStart(it), text.getLineEnd(it)) }
        }.filter { lines -> lines.dropLast(1).any { !it.endsWith(' ') } }.map { it.joinToString(" | ") }
    }

    /** Held, the home row shrinks a little while the app's motion is on (AuroraMotion.press); let go, it is whole. */
    @Test fun theHomeRowShrinksWhileHeldOnlyWithMotion() {
        fun width(row: SemanticsNodeInteraction) = row.fetchSemanticsNode().boundsInRoot.width
        assets = twoAssets()
        fun heldWidth(): Pair<Float, Float> {
            home()
            val row = compose.onNode(hasContentDescription("Другие активы: " + Formats.money(2000.0) + ". Открыть"))
            val whole = width(row)
            row.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(SETTLE_MS)
            val held = width(row)
            row.performTouchInput { up() }
            compose.mainClock.advanceTimeBy(SETTLE_MS)
            assertEquals("Whole again once let go", whole, width(row), 1f)
            return whole to held
        }
        val (still, stillHeld) = heldWidth()
        assertEquals("Without motion it keeps its size", still, stillHeld, 0f)
        motion.start()
        try {
            val (whole, held) = heldWidth()
            assertEquals("Held, it shrinks to 97%", whole * PRESSED, held, 1f)
        } finally {
            motion.stop()
        }
        assertEquals("Each tap opened the page", 2, opened)
    }

    @Test fun theHomeRowAndThePageShowTheTotalUnlessHidden() {
        assets = twoAssets()
        assertEquals(2000.0, screen.totalUsd()!!, 0.0)
        val home = home()
        assertTrue(texts(home).contains(Formats.money(2000.0)))
        assertTrue(texts(home).contains("2 актива"))
        val page = page()
        assertTrue(texts(page).contains("Наличные"))
        assertTrue(texts(page).contains(Formats.moneyIn(1500.0, "USD")))
        hidden = true
        val secret = page()
        assertFalse(texts(secret).contains(Formats.moneyIn(1500.0, "USD")))
        assertTrue(texts(secret).contains(OtherAssetsScreen.PRIVATE_VALUE))
    }

    @Test fun thePageListsEveryAssetAndTheTotalCapital() {
        assets = twoAssets()
        snapshot = coins()
        val shown = texts(page())
        assertEquals(
            listOf(
                "Наличные, вклады, золото, недвижимость. Входят в общий капитал, но не в криптоаналитику.",
                "+  Добавить актив",
                "Наличные", "USD", Formats.moneyIn(1500.0, "USD"),
                "Сейф", "USD", Formats.moneyIn(500.0, "USD"),
                "ОБЩИЙ КАПИТАЛ", Formats.money(34200.0 + 2000.0),
            ),
            shown,
        )
    }

    /** The capital counts the portfolio as its home page does: with what its exchanges hold. */
    @Test fun theTotalCapitalCountsWhatThePortfoliosExchangesHold() {
        assets = twoAssets()
        snapshot = coins()
        exchanges = 30_029.4
        assertEquals(
            listOf("ОБЩИЙ КАПИТАЛ", Formats.money(34200.0 + 30_029.4 + 2000.0)),
            texts(page()).takeLast(2),
        )
        assertTrue("The home row is the other assets alone", texts(home()).contains(Formats.money(2000.0)))
        hidden = true
        assertFalse(texts(page()).any { it.contains(Formats.money(34200.0 + 30_029.4 + 2000.0)) })
    }

    @Test fun eachRowIsAnnouncedAsOneSentence() {
        assets = twoAssets()
        assertEquals(
            listOf(
                "Наличные USD. " + Formats.moneyIn(1500.0, "USD") + ". Изменить или удалить",
                "Сейф USD. " + Formats.moneyIn(500.0, "USD") + ". Изменить или удалить",
            ),
            descriptions(page()),
        )
    }

    @Test fun anAssetInAnotherCurrencyShowsItsUsdValueOrThatTheRateIsMissing() {
        assets = listOf(Portfolio.OtherAsset("deposit", "Вклад", 920.0, "EUR"))
        snapshot = coins()
        val waiting = texts(page())
        assertTrue(waiting.toString(), waiting.contains("курс не загружен"))
        assertFalse("No total without the rate", waiting.contains("ОБЩИЙ КАПИТАЛ"))
        Formats.rates = mapOf("EUR" to 0.92)
        val priced = texts(page())
        assertTrue(priced.toString(), priced.contains(Formats.moneyIn(920.0, "EUR")))
        assertTrue(priced.toString(), priced.contains(Formats.money(1000.0)))
        assertTrue(priced.toString(), priced.contains(Formats.money(34200.0 + 1000.0)))
    }

    @Test fun anIncompleteSnapshotOrALoadingLedgerShowsNoTotal() {
        assets = twoAssets()
        assertFalse(texts(page()).contains("ОБЩИЙ КАПИТАЛ"))
        ready = false
        assertEquals(emptyList<String>(), texts(page()))
    }

    @Test fun theButtonOpensAnEmptyFormAndARowOpensItsAsset() {
        assets = twoAssets()
        val page = page()
        tapText(page, "+  Добавить актив")
        idle()
        assertEquals("", fields(shownForm!!.window!!.decorView)[0].text)
        assertEquals(1, ShadowDialog.getShownDialogs().size)
        shownForm!!.dismiss()
        tapRow(page, "Сейф USD. " + Formats.moneyIn(500.0, "USD") + ". Изменить или удалить")
        idle()
        val (name, value) = fields(shownForm!!.window!!.decorView)
        assertEquals("Сейф", name.text)
        assertEquals("500.0", value.text)
    }

    @Test fun thePageIsShownInEnglish() {
        AppLanguage.use(true)
        assets = listOf(Portfolio.OtherAsset("cash", "Cash", 1500.0, "USD"))
        snapshot = coins()
        val shown = texts(page())
        assertTrue(shown.toString(), shown.none(::hasCyrillic))
        assertTrue(shown.toString(), shown.contains("TOTAL CAPITAL"))
        assertTrue(descriptions(page()).toString(), descriptions(page()).none(::hasCyrillic))
    }

    @Test fun theFormSavesTheTypedAssetAndRejectsAWordForTheValue() {
        screen.showEditor(null)
        idle()
        val dialog = shownForm!!
        val (name, value) = fields(dialog.window!!.decorView)
        name.type("Вклад")
        value.type("abc")
        UiDialogs.positive(dialog).press()
        idle()
        assertTrue(saved.isEmpty())
        assertTrue(texts(dialog.window!!.decorView).contains("Укажите стоимость числом."))
        value.type("1234.5")
        UiDialogs.positive(dialog).press()
        assertEquals(1, saved.size)
        assertEquals("Вклад", saved[0].name)
        assertEquals(1234.5, saved[0].value, 0.0)
        assertEquals("USD", saved[0].currency)
    }

    /**
     * The form draws its currencies again when one is chosen, after the dialog was shown: the new options are said
     * in English all the same.
     */
    @Test fun inEnglishTheFormsCurrenciesAreSaidInEnglishAfterAChoice() {
        AppLanguage.use(true)
        screen.showEditor(null)
        idle()
        val form = shownForm!!.window!!.decorView
        val codes = listOf("USD", "RUB", "EUR")
        fun currencies() = UiNodes.all(form).map { it.description }.filter { d -> codes.any { d.contains(": $it") } }
        assertEquals(listOf("Currency: USD, selected", "Currency: RUB", "Currency: EUR"), currencies())
        assertTrue(UiNodes.find(form, "Currency: RUB")!!.click())
        shown()
        assertEquals(listOf("Currency: USD", "Currency: RUB, selected", "Currency: EUR"), currencies())
    }

    @Test fun typedNumbersReadSpacesAndBothDecimalMarks() {
        fun read(raw: String) = ViewKit.number(raw)
        assertEquals(1234.5, read("1 234,5"), 0.0)
        assertEquals(1234.5, read("1,234.5"), 0.0)
        assertEquals(1234.5, read("1 234.5"), 0.0)
        assertEquals(0.25, read(" 0,25 "), 0.0)
    }

    private companion object {
        /** Longer than the press and the release take. */
        const val SETTLE_MS = 500L

        /** How much of its size a held row keeps (AuroraMotion.press). */
        const val PRESSED = .97f

        const val ANDROID_14 = 34
        const val LARGEST_TYPE = 2f
    }
}
