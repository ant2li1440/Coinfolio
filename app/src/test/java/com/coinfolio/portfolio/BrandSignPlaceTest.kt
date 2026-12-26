package com.coinfolio.portfolio

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.ui.exchanges.ExchangeBlock
import com.coinfolio.portfolio.ui.exchanges.ExchangesColors
import com.coinfolio.portfolio.ui.exchanges.ExchangesPage
import com.coinfolio.portfolio.ui.kit.ButtonLabel
import com.coinfolio.portfolio.ui.kit.KitBrand
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.LedgerLine
import com.coinfolio.portfolio.ui.kit.PageAction
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.HomeSections
import com.coinfolio.portfolio.ui.portfolio.SectionRow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Where the sign of an exchange or of a wallet stands and what it moves: before the title on «Биржи и кошельки»,
 * taking room that the line «подключена / не подключена» then may not have beside the title; and before the two lines
 * of a followed address's row on the home page. (How the signs look is recorded with the pages.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrandSignPlaceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val density = activity.resources.displayMetrics.density

    private var column by mutableStateOf(FULL_DP)
    private var part by mutableStateOf<PagePart?>(null)
    private val view = ComposeView(activity).apply {
        // The outer box takes the window's exact width off the column, which is then as wide as asked.
        setContent { Box { Box(Modifier.width(column.dp)) { part?.Content() } } }
    }

    init {
        activity.setContentView(view)
    }

    @After fun close() {
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** [shown] in a column [wide] dp wide, laid out. */
    private fun show(shown: PagePart, wide: Int = FULL_DP): View {
        part = shown
        column = wide
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
        return view
    }

    private fun text(root: View, value: String): android.graphics.Rect {
        val texts = UiNodes.texts(root, whole = true)
        return texts.singleOrNull { it.value == value }?.bounds ?: error("No «$value»: ${texts.map { it.value }}")
    }

    /** Coinbase, not connected, with [brand] before its title. */
    private fun exchange(brand: KitBrand?): PagePart {
        val colors = ExchangesColors(kit.ink, kit.muted, kit.line, kit.positive, kit.negative)
        val connect = PageAction(ButtonLabel(BUTTON, null), kit.pageButtonLook(0), true) {}
        return ExchangesPage().part(listOf(ExchangeBlock(TITLE, false, null, connect, brand)), false, colors) { false }
    }

    /** The line that says the exchange is not connected (in the language the test runs in). */
    private fun state(root: View) =
        UiNodes.texts(root, whole = true).single { it.value != TITLE && it.value != BUTTON }.bounds

    /** Whether «НЕ ПОДКЛЮЧЕНА» stands beside the title, in a column [wide] dp wide. */
    private fun beside(brand: KitBrand?, wide: Int): Boolean {
        val root = show(exchange(brand), wide)
        return state(root).top < text(root, TITLE).bottom
    }

    /**
     * The sign takes its room from the title's line: there are widths at which «НЕ ПОДКЛЮЧЕНА» fits beside the title
     * alone and goes under it once the sign stands before the title; and beside a title with a sign, neither is
     * drawn over the other, and the title begins after the sign and the space between them.
     */
    @Test fun theSignTakesItsRoomFromTheLineOfTheTitle() {
        val brand = BrandLogos.exchange("coinbase")
        val widths = (NARROW_DP..FULL_DP step STEP_DP).toList()
        val moved = widths.filter { beside(null, it) && !beside(brand, it) }
        assertTrue("At some width the sign leaves no room for the state beside the title: $moved", moved.isNotEmpty())
        assertTrue("The widest column has room for all three", beside(brand, FULL_DP))
        val root = show(exchange(brand))
        val title = text(root, TITLE)
        val state = state(root)
        assertTrue("$title, $state", title.right <= state.left)
        assertEquals("After the sign and the gap", ((SIGN_DP + GAP_DP) * density).toInt(), title.left - plain().left)
    }

    /** Where the title begins without a sign, in the widest column. */
    private fun plain() = text(show(exchange(null)), TITLE)

    /** On the home page the row of a followed address begins with the sign of its wallet: its lines move over. */
    @Test fun theRowOfAnAddressOnTheHomePageBeginsWithTheSignOfItsWallet() {
        val line = LedgerLine("Cold", "обновлено 12:00", "$1,00", "", kit.ink, "Cold: $1,00")
        val colors = KitColors.from(AuroraTheme.palette(activity))
        fun row(brand: KitBrand?) = HomeSections.part(null, listOf(SectionRow(line, {}, brand)), colors, false)
        val without = text(show(row(null)), "Cold").left
        val ledger = KitBrand("Ledger", R.drawable.brand_wallet_ledger)
        val with = text(show(row(ledger)), "Cold").left
        assertEquals(((ROW_SIGN_DP + ROW_GAP_DP) * density).toInt(), with - without)
        val letter = text(show(row(KitBrand("Tangem", null))), "Cold").left
        assertEquals("A sign of a letter is as wide", with, letter)
    }

    private companion object {
        const val TITLE = "Coinbase"
        const val BUTTON = "Подключить Coinbase"
        const val FULL_DP = 393
        const val NARROW_DP = 200
        const val STEP_DP = 6
        const val SIGN_DP = 30
        const val GAP_DP = 10
        const val ROW_SIGN_DP = 32
        const val ROW_GAP_DP = 12
    }
}
