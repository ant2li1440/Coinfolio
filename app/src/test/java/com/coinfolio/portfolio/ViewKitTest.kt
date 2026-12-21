package com.coinfolio.portfolio

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitFieldFit
import com.coinfolio.portfolio.ui.kit.KitOptions
import com.coinfolio.portfolio.ui.kit.OptionRow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The shared looks and parts of the screens (ViewKit) keep the rules the screens relied on inside MainActivity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ViewKitTest {
    private val context: Context = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
    private val kit = ViewKit(context, AuroraMotion(context as Activity, context.getSharedPreferences("kit", 0)),
        CoinLogoLoader(context)) { hidden }.apply { setPalette(AuroraTheme.palette(context)) }

    @After fun russian() = AppLanguage.use(false)

    /**
     * An option's description is its row's prefix and its label, as the page gives them (in the app's language), and
     * after the chosen one what the app's resources say of it in that language.
     */
    @Test fun inEnglishAnOptionOfAPageIsSaidWhollyInEnglish() {
        AppLanguage.use(true)
        val period = OptionRow(listOf("24h", "All"), 1, "Period: ")
        val row = ComposeView(context).apply { setContent { KitOptions(period, kit.optionColors(), kit.motion()) {} } }
        (context as Activity).setContentView(row)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Period: 24h", "Period: All, selected"), UiNodes.all(row).map { it.description })
    }

    /**
     * The gain and loss colours of the first version become the palette's own and are muted while the amounts are
     * hidden; another colour stays. Read as a text in each shows it ([ViewKit.tone]), as the pages' notes are coloured.
     */
    @Test fun oldGreenAndRedFollowThePaletteAndHideWithTheAmounts() {
        val p = AuroraTheme.palette(context)
        assertEquals(p.negativeText, kit.tone(ViewKit.LEGACY_NEGATIVE))
        assertEquals(p.positiveText, kit.tone(ViewKit.LEGACY_POSITIVE))
        hidden = true
        assertEquals(kit.muted, kit.tone(ViewKit.LEGACY_NEGATIVE))
        assertEquals(kit.muted, kit.tone(ViewKit.LEGACY_POSITIVE))
        // Plain text keeps its colour either way.
        assertEquals(kit.ink, kit.tone(kit.ink))
    }

    /**
     * A row naming a coin in a form says its name, and its ID when asked, in the theme's ink, beside the coin's sign;
     * «Выберите монету» draws its coins in the purchase form's colours, the words searched for from the start of
     * their row.
     */
    @Test fun aCoinRowSaysItsCoinAndTheChoiceOfCoinsIsDrawnAsThePurchaseForm() {
        val ethereum = Portfolio.asset("ethereum")
        assertEquals("Ethereum · ETH\nID: ethereum", ViewKit.assetTitle(ethereum, true))
        assertEquals("Ethereum · ETH", ViewKit.assetTitle(ethereum, false))
        assertEquals(kit.ink, kit.formLook().ink)
        assertEquals("ethereum", kit.coinSign(ethereum).id)
        val choice = kit.coinChoiceLook()
        assertEquals(kit.purchasePageLook().ink, choice.page.ink)
        assertEquals(kit.purchasePageLook().page, choice.page.page)
        assertEquals(KitFieldFit.SEARCH, choice.search.field.fit)
    }
}
