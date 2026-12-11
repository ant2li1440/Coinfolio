package com.coinfolio.portfolio

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.domain.Portfolio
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

    @After fun russian() = I18n.use(false)

    /**
     * Each part of an option's description is translated by itself: «Всё» is too short to be translated
     * inside a longer text, so «Период: Всё, выбрано» translated whole kept «Всё».
     */
    @Test fun inEnglishAnOptionOfAPageIsSaidWhollyInEnglish() {
        I18n.use(true)
        val period = OptionRow(listOf("24ч", "Всё"), 1, "Период: ")
        val row = ComposeView(context).apply { setContent { KitOptions(period, kit.optionColors(), kit.motion()) {} } }
        (context as Activity).setContentView(row)
        I18n.translateTree(row) // as ScreenRenderer translates a page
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
     * A row naming a coin in a form says its name, and its ID when asked; the list of coins in «Выберите монету» says
     * the same of each coin, in the theme's ink, beside the coin's sign.
     */
    @Test fun aCoinRowSaysItsCoinInComposeAsTheListOfCoinsDoes() {
        val ethereum = Portfolio.asset("ethereum")
        assertEquals("Ethereum · ETH\nID: ethereum", ViewKit.assetTitle(ethereum, true))
        assertEquals("Ethereum · ETH", ViewKit.assetTitle(ethereum, false))
        // The list of coins draws each name in the ink of the form it is in, beside its sign.
        assertEquals(kit.ink, kit.formLook().ink)
        assertEquals(listOf("ethereum"), kit.coinSigns(listOf(ethereum)).map { it.id })
    }
}
