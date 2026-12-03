package com.coinfolio.portfolio

import android.app.Activity
import android.content.Context
import androidx.activity.ComponentActivity
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** The shared View building blocks keep the rules the screens relied on inside MainActivity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ViewKitTest {
    private val context: Context = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var hidden = false
    private val kit = ViewKit(context, AuroraMotion(context as Activity, context.getSharedPreferences("kit", 0)),
        CoinLogoLoader(context)) { hidden }.apply { setPalette(AuroraTheme.palette(context)) }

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
        val field = kit.input(card, "Количество", "0.5", android.text.InputType.TYPE_CLASS_NUMBER)
        assertEquals("0.5", field.text.toString())
        assertEquals(2, card.childCount)  // label and field
    }
}
