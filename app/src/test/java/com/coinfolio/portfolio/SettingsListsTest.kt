package com.coinfolio.portfolio

import android.app.AlertDialog
import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.settings.SettingsViewModel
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
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog

/**
 * The lists of the settings that pick one thing: «Язык интерфейса» and «Постоянное изображение» (from «Внешний вид»).
 * Each is read as a person sees it (UiDialogs), so these tests held for the platform's dialogs before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsListsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }
        .apply { setPalette(AuroraTheme.palette(activity)) }
    private val model = SettingsViewModel(SettingsRepository(activity))

    /** Shows a dialog as the app does (PageGraph): translated, styled, and with what Compose needs in a dialog. */
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val calls = mutableListOf<String>()
    private val dialogs = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = model
        override fun dialog(): AlertDialog.Builder = shower.builder()
        override fun question(): KitDialog.Builder = shower.question()
        override fun show(dialog: AlertDialog) = shower.show(dialog)
        override fun render() { calls += "render" }
        override fun recreate() { calls += "recreate" }
        override fun requestNotifications() { calls += "permission" }
        override fun setAppearance(mode: String) { calls += "theme $mode" }
        override fun setDisplayCurrency(code: String) { calls += "currency $code" }
        override fun formatChanged() { calls += "format" }
        override fun versionName() = "9.9.9"
    })

    @Before fun russian() = I18n.use(false)

    @After fun restore() {
        shower.dismissAll()
        ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.dismiss() }
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        I18n.use(false)
    }

    /** The dialog shown last (drawn by Compose or not), once Compose has drawn it. */
    private fun shown(): Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** What [list] offers: its title, its rows, the row checked (-1 when none is) and its one button. */
    private fun offered(list: Dialog): List<Any?> {
        assertFalse("Nothing to agree to", UiDialogs.positive(list).shown)
        val button = UiDialogs.negative(list).text
        return listOf(UiDialogs.title(list), UiDialogs.items(list), UiDialogs.chosen(list), button)
    }

    /** Taps the row [index] of [list], and lets what it does happen. */
    private fun choose(list: Dialog, index: Int) {
        assertTrue("The row handled the tap", UiDialogs.choose(list, index))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Presses [list]'s button that goes back, and lets it close. */
    private fun close(list: Dialog) {
        assertTrue("«Закрыть» handled the tap", UiDialogs.negative(list).press())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <T : View> find(v: View, type: Class<T>, out: MutableList<T> = mutableListOf()): List<T> {
        if (type.isInstance(v)) out += type.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), type, out)
        return out
    }

    /** Opens «Внешний вид» and picks «Постоянное изображение» [named] so in it: that opens the list of artworks. */
    private fun fixedArtList(named: String = "Постоянное изображение"): Dialog {
        dialogs.showAppearance()
        shadowOf(Looper.getMainLooper()).idle()
        val appearance = ShadowAlertDialog.getLatestAlertDialog()
        find(appearance.window!!.decorView, RadioButton::class.java).single { it.text == named }.performClick()
        return shown()
    }

    @Test fun theLanguageListChecksTheLanguageInUseAndOffersToGoBack() {
        dialogs.showLanguage()

        // Each language is named in its own language, so it can be found in either.
        assertEquals(listOf("Язык интерфейса", listOf("Русский", "English", "Как в системе"), 2, "Отмена"),
            offered(shown()))
    }

    @Test fun choosingAnotherLanguageSavesItAndOpensTheScreensAnew() {
        dialogs.showLanguage()
        val list = shown()

        choose(list, 1)
        assertFalse("The list closed", list.isShowing)
        assertEquals(I18n.EN, I18n.mode(activity))
        assertEquals(listOf("recreate"), calls)
    }

    @Test fun choosingTheLanguageInUseOrClosingTheListChangesNothing() {
        model.setLanguage(I18n.RU)
        dialogs.showLanguage()
        val list = shown()
        assertEquals("Русский is checked", 0, UiDialogs.chosen(list))

        choose(list, 0)
        assertFalse("The list closed", list.isShowing)
        dialogs.showLanguage()
        close(shown())
        assertEquals(I18n.RU, I18n.mode(activity))
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun theLanguageListIsOfferedInEnglish() {
        I18n.use(true)
        dialogs.showLanguage()

        assertEquals(listOf("Interface language", listOf("Русский", "English", "As on the phone"), 2, "Cancel"),
            offered(shown()))
    }

    @Test fun theFixedArtworkListOffersEveryArtworkAndKeepsTheOneChosen() {
        val list = fixedArtList()
        assertEquals(LivingArt.MODE_FIXED, LivingArt.mode(activity))
        assertEquals(listOf("Постоянное изображение", ARTWORKS, -1, "Закрыть"), offered(list))

        choose(list, 3)
        assertFalse("The list closed", list.isShowing)
        assertEquals("art_marble_white_1", LivingArt.fixed(activity))
        assertEquals(listOf("render"), calls)
    }

    @Test fun closingTheFixedArtworkListChoosesNoArtwork() {
        close(fixedArtList())

        assertNull(LivingArt.fixed(activity))
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun theFixedArtworkListIsOfferedInEnglish() {
        I18n.use(true)
        val artworks = listOf("Black granite · 1", "Burgundy marble · 2", "Emerald marble · 3", "White marble · 4",
            "White marble · 5")

        assertEquals(listOf("Fixed artwork", artworks, -1, "Close"), offered(fixedArtList("Fixed artwork")))
    }

    @Test fun bothListsAreDrawnByCompose() {
        dialogs.showLanguage()
        assertEquals("KitDialog", shown().javaClass.simpleName)
        assertEquals("KitDialog", fixedArtList().javaClass.simpleName)
    }

    private companion object {
        /** Every artwork, by its kind and its place among all of them (LivingArt.all). */
        val ARTWORKS = listOf("Чёрный гранит · 1", "Бордовый мрамор · 2", "Изумрудный мрамор · 3", "Белый мрамор · 4",
            "Белый мрамор · 5")
    }
}
