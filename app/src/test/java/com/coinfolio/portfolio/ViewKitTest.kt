package com.coinfolio.portfolio

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitKeyboard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The shared View building blocks keep the rules the screens relied on inside MainActivity. */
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
        val row = kit.options(arrayOf("24ч", "Всё"), 1, "Период: ") {}
        (context as Activity).setContentView(row)
        I18n.translateTree(row) // as ScreenRenderer translates a page
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Period: 24h", "Period: All, selected"), UiNodes.all(row).map { it.description })
    }

    @Test fun oldGreenAndRedFollowThePaletteAndHideWithTheAmounts() {
        val p = AuroraTheme.palette(context)
        val loss = kit.text("-5 %", 14, ViewKit.LEGACY_NEGATIVE, false)
        assertEquals(p.negativeText, loss.currentTextColor)
        assertEquals("aurora.negative", loss.tag)
        val gain = kit.text("+5 %", 14, ViewKit.LEGACY_POSITIVE, false)
        assertEquals(p.positiveText, gain.currentTextColor)
        hidden = true
        assertEquals(kit.muted, kit.text("-5 %", 14, ViewKit.LEGACY_NEGATIVE, false).currentTextColor)
        // Plain text keeps its colour either way.
        assertEquals(kit.ink, kit.text("BTC", 14, kit.ink, false).currentTextColor)
    }

    @Test fun buttonsCardsAndFieldsKeepTheirRolesAndSizes() {
        val box = LinearLayout(context)
        var clicks = 0
        val primary = kit.styledButton("Сохранить", { clicks++ }, 1, false)
        assertEquals("aurora.primary", primary.tag)
        assertEquals("aurora.button", kit.styledButton("Отмена", {}, 0, false).tag)
        assertEquals("aurora.primary", kit.styledButton("1м", {}, 0, true).tag)
        assertEquals(kit.dp(48), primary.minHeight)
        primary.performClick()
        assertEquals(1, clicks)
        val card = kit.card(box)
        assertEquals(1, box.childCount)
        assertEquals(kit.dp(16), card.paddingLeft)
        val field = kit.field(card, "Количество", KitFieldState("0.5"), FormParts.NO_WORDS, KitKeyboard.DECIMAL)
        assertEquals(1, card.childCount) // the field with its label above it
        assertEquals(field, card.getChildAt(0))
        val place = field.layoutParams as LinearLayout.LayoutParams
        assertEquals(LinearLayout.LayoutParams.MATCH_PARENT, place.width)
        assertEquals(kit.dp(10), place.bottomMargin)
    }
}
