package com.coinfolio.portfolio

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.State
import androidx.compose.ui.platform.ComposeView
import com.coinfolio.portfolio.domain.Portfolio
import com.coinfolio.portfolio.ui.kit.KitFieldState
import com.coinfolio.portfolio.ui.kit.KitFormLineView
import com.coinfolio.portfolio.ui.kit.KitKeyboard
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
        val period = OptionRow(listOf("24ч", "Всё"), 1, "Период: ")
        val row = ComposeView(context).apply { setContent { KitOptions(period, kit.optionColors(), kit.motion()) {} } }
        (context as Activity).setContentView(row)
        I18n.translateTree(row) // as ScreenRenderer translates a page
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("Period: 24h", "Period: All, selected"), UiNodes.all(row).map { it.description })
    }

    /**
     * The gain and loss colours of the first version become the palette's own, with their roles (a dialog restyled for
     * a new theme colours a text by its role), and are muted while the amounts are hidden; another colour stays. Read
     * from a form's line, the text of a form that still takes a colour.
     */
    @Test fun oldGreenAndRedFollowThePaletteAndHideWithTheAmounts() {
        val p = AuroraTheme.palette(context)
        val loss = kit.formLine(14, ViewKit.LEGACY_NEGATIVE, false)
        assertEquals(p.negativeText, shown(loss))
        assertEquals("aurora.negative", loss.tag)
        val gain = kit.formLine(14, ViewKit.LEGACY_POSITIVE, false)
        assertEquals(p.positiveText, shown(gain))
        assertEquals("aurora.positive", gain.tag)
        hidden = true
        assertEquals(kit.muted, shown(kit.formLine(14, ViewKit.LEGACY_NEGATIVE, false)))
        // Plain text keeps its colour either way.
        assertEquals(kit.ink, shown(kit.formLine(14, kit.ink, false)))
    }

    /** The colour [line] says its text in: held as a note's colour is (KitNote.recolor). */
    private fun shown(line: KitFormLineView): Int = (line.getTag(R.id.kit_note_color) as State<*>).value as Int

    @Test fun buttonsAndFieldsKeepTheirRolesAndSizes() {
        val box = LinearLayout(context)
        // A dialog's button: its role, so an open dialog gives it the theme's look, and its place in a column.
        // How it is drawn, said and tapped: DialogButtonsLookTest and the tests of each dialog and form.
        val primary = kit.dialogButton("Сохранить", {}, true)
        assertEquals("aurora.primary", primary.tag)
        assertEquals("aurora.button", kit.dialogButton("Отмена", {}).tag)
        val spot = primary.layoutParams as LinearLayout.LayoutParams
        assertEquals(LinearLayout.LayoutParams.MATCH_PARENT, spot.width)
        assertEquals(kit.dp(4), spot.topMargin)
        assertEquals(kit.dp(4), spot.bottomMargin)
        val field = kit.field(box, "Количество", KitFieldState("0.5"), FormParts.NO_WORDS, KitKeyboard.DECIMAL)
        assertEquals(1, box.childCount) // the field with its label above it
        assertEquals(field, box.getChildAt(0))
        val place = field.layoutParams as LinearLayout.LayoutParams
        assertEquals(LinearLayout.LayoutParams.MATCH_PARENT, place.width)
        assertEquals(kit.dp(10), place.bottomMargin)
    }

    /**
     * A note of a dialog or form keeps the role of its colour, so an open dialog gives it the theme's colour, and its
     * place in a column. How it is drawn: the pictures of the forms (BookFormLookTest and the like).
     */
    @Test fun aFormNoteKeepsItsRoleAndPlace() {
        val box = LinearLayout(context)
        kit.addFormNote(box, "Стоимость", 13, kit.muted)
        kit.addFormNote(box, "Отдаёте BTC", 19, kit.ink)
        assertEquals(listOf("aurora.muted", "aurora.text"), (0 until box.childCount).map { box.getChildAt(it).tag })
        val place = box.getChildAt(0).layoutParams as LinearLayout.LayoutParams
        assertEquals(LinearLayout.LayoutParams.MATCH_PARENT, place.width)
        assertEquals(LinearLayout.LayoutParams.WRAP_CONTENT, place.height)
    }

    /**
     * A line of a form keeps the role of its colour, so an open dialog gives it the theme's colour; given another
     * colour (as «Проверяем ключ…» turns into what the exchange answered), it takes that colour's role. How it is
     * drawn and recoloured: the pictures of the forms (ExchangeConnectLookTest and the like).
     */
    @Test fun aFormLineKeepsTheRoleOfItsColour() {
        val line = kit.formLine(12, kit.negative, false)
        assertEquals("aurora.negative", line.tag)
        kit.recolorLine(line, kit.muted)
        assertEquals("aurora.muted", line.tag)
        assertEquals("aurora.muted", kit.formLine(13, kit.muted, true).tag)
    }

    /** A text of a form (its heading, a label) says what it was made with, in the role of its colour. */
    @Test fun aFormTextSaysWhatItWasMadeWith() {
        val heading = kit.formText("Добавить покупку", 21, kit.ink, true)
        assertEquals("Добавить покупку", heading.getText())
        assertEquals("aurora.text", heading.tag)
    }

    /**
     * A row naming a coin in a dialog or form says its name, and its ID when asked, in a text drawn by Compose; the
     * list of coins in «Выберите монету» says the same of each coin, in the theme's ink, beside the coin's sign.
     */
    @Test fun aCoinRowSaysItsCoinInComposeAsTheListOfCoinsDoes() {
        val ethereum = Portfolio.asset("ethereum")
        val named = kit.assetRow(ethereum, 14, true).getChildAt(1) as KitFormLineView
        assertEquals("Ethereum · ETH\nID: ethereum", named.getText())
        assertEquals("aurora.text", named.tag)
        assertEquals("Ethereum · ETH", (kit.assetRow(ethereum, 17, false).getChildAt(1) as KitFormLineView).getText())
        assertEquals("Ethereum · ETH\nID: ethereum", ViewKit.assetTitle(ethereum, true))
        assertEquals("Ethereum · ETH", ViewKit.assetTitle(ethereum, false))
        // The list of coins draws each name in the ink of the form it is in, beside its sign.
        assertEquals(kit.ink, kit.formLook().ink)
        assertEquals(listOf("ethereum"), kit.coinSigns(listOf(ethereum)).map { it.id })
    }
}
