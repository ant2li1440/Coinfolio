package com.coinfolio.portfolio

import android.app.Dialog
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
    private val model = SettingsViewModel(AppContainer.of(activity).settings)

    /** Shows a dialog as the app does (PageGraph): styled, and with what Compose needs in a dialog. */
    private val shower = AccountDialogs(activity, kit, motion) { false }
    private val calls = mutableListOf<String>()
    private val dialogs = SettingsDialogs(activity, kit, motion, object : SettingsDialogs.Host {
        override fun settings() = model
        override fun question(): KitDialog.Builder = shower.question()
        override fun show(dialog: Dialog) = shower.show(dialog)
        override fun render() { calls += "render" }
        override fun recreate() { calls += "recreate" }
        override fun requestNotifications() { calls += "permission" }
        override fun setAppearance(mode: String) { calls += "theme $mode" }
        override fun setDisplayCurrency(code: String) { calls += "currency $code" }
        override fun formatChanged() { calls += "format" }
        override fun versionName() = "9.9.9"
    })

    @Before fun russian() = AppLanguage.use(false)

    @After fun restore() {
        shower.dismissAll()
        ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.dismiss() }
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        AppLanguage.use(false)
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

    /** Opens «Внешний вид» and picks «Постоянное изображение» [named] so in it: that opens the list of artworks. */
    private fun fixedArtList(named: String = "Постоянное изображение"): Dialog {
        dialogs.showAppearance()
        shadowOf(Looper.getMainLooper()).idle()
        val appearance = ShadowDialog.getLatestDialog()
        assertTrue(UiToggles.find(appearance.window!!.decorView, named).click())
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
        assertEquals(AppLanguage.EN, AppLanguage.mode(activity))
        assertEquals(listOf("recreate"), calls)
    }

    @Test fun choosingTheLanguageInUseOrClosingTheListChangesNothing() {
        model.setLanguage(AppLanguage.RU)
        dialogs.showLanguage()
        val list = shown()
        assertEquals("Русский is checked", 0, UiDialogs.chosen(list))

        choose(list, 0)
        assertFalse("The list closed", list.isShowing)
        dialogs.showLanguage()
        close(shown())
        assertEquals(AppLanguage.RU, AppLanguage.mode(activity))
        assertEquals(emptyList<String>(), calls)
    }

    /** «Глаз» hides everything until told to leave the percents; a choice shows at once, the same one does nothing. */
    @Test fun theEyeIsToldWhatToHide() {
        dialogs.showEye()
        val all = shown()
        val choices = listOf("Скрывать всё", "Скрывать только суммы, проценты видны")
        assertEquals(listOf("Глаз", choices, 0, "Отмена"), offered(all))
        choose(all, 0)
        assertFalse("The list closed", all.isShowing)
        assertEquals(emptyList<String>(), calls)

        dialogs.showEye()
        choose(shown(), 1)
        assertTrue(model.eyeKeepsPercents())
        assertEquals(listOf("render"), calls)
        dialogs.showEye()
        assertEquals("What is chosen is checked", 1, UiDialogs.chosen(shown()))
        choose(shown(), 0)
        assertFalse("Everything is hidden again", model.eyeKeepsPercents())
    }

    @Test fun theLanguageListIsOfferedInEnglish() {
        AppLanguage.use(true)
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
        AppLanguage.use(true)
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
