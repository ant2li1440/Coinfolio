package com.coinfolio.portfolio

import android.app.Dialog
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.coinfolio.portfolio.ui.kit.EyeLook
import com.coinfolio.portfolio.ui.kit.HeadingEye
import com.coinfolio.portfolio.ui.kit.PagePart
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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

/** The brand row offers what the page allows; the menu acts only for the session that opened it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PageHeaderTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val motion = AuroraMotion(activity, activity.getSharedPreferences("m", 0))
    private val theme = AuroraTheme.palette(activity)
    private val kit = ViewKit(activity, motion, CoinLogoLoader(activity)) { false }.apply { setPalette(theme) }
    private val content = LinearLayout(activity)
    private val calls = mutableListOf<String>()
    private var signed = true
    private var subpage = false
    private var home = true
    private var session = true
    private val dialogs = AccountDialogs(activity, kit, motion) { false }

    private val header = PageHeader(activity, kit, object : PageHeader.Host {
        override fun signedIn() = signed
        override fun subpage() = subpage
        override fun home() = home
        override fun toggleTheme() { calls += "theme" }
        override fun toggleSearch() { calls += "search" }
        override fun eye() = HeadingEye(EyeLook(false, false, kit.accent)) { calls += "eye" }
        override fun question(): KitDialog.Builder = dialogs.question()
        override fun uid() = "alice"
        override fun generation() = 7L
        override fun sameSession(uid: String, generation: Long): Boolean {
            calls += "check $uid $generation"
            return session
        }
        override fun openHistory() { calls += "history" }
        override fun refreshPrices() { calls += "refresh" }
        override fun exportExcel() { calls += "excel" }
        override fun exportJson() { calls += "export" }
        override fun importJson() { calls += "import" }
        override fun importTrades() { calls += "trades" }
        override fun openSettings() { calls += "settings" }
        override fun back() { calls += "back" }
    })

    /** The header is built on screen, as on a page, so every control can be found and tapped; in Russian. */
    @Before fun onScreen() {
        AppLanguage.use(false)
        activity.setContentView(content)
    }

    /** Lets Compose finish what the test started (see InsightsScreenTest). */
    @After fun settle() {
        dialogs.dismissAll()
        AppLanguage.use(false)
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** «Портфель», once it shows. */
    private fun menu(): Dialog {
        header.showMenu()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return ShadowDialog.getLatestDialog()
    }

    /** Picks the row [index] of [list] as a finger would, and lets what it does happen. */
    private fun choose(list: Dialog, index: Int) {
        assertTrue(UiDialogs.choose(list, index))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** What [list] offers: its title, its rows, its button that goes back and whether it offers another. */
    private fun offered(list: Dialog) = listOf(
        UiDialogs.title(list),
        UiDialogs.items(list),
        UiDialogs.negative(list).text,
        UiDialogs.positive(list).shown,
    )

    /**
     * What [add] puts in a page, drawn as the app draws a page: one Compose view, with TOP_DP of room over its parts so
     * they are not at the corner of the screen.
     */
    private fun page(add: (MutableList<PagePart>) -> Unit): View {
        val parts = mutableListOf<PagePart>()
        add(parts)
        content.removeAllViews()
        val page = partsView(activity, parts, Rect(0, kit.dp(TOP_DP), 0, 0))
        content.addView(page, LinearLayout.LayoutParams(-1, -1))
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdleIfShown()
        return page
    }

    /** The theme switch said as [expected] is where the header says it is: the new theme grows from there. */
    private fun assertSwitchPlace(page: View, expected: String) {
        val switch = UiNodes.find(page, expected)!!
        val view = header.themeSwitchView()!!
        val at = IntArray(2).also { view.getLocationOnScreen(it) }
        assertEquals(switch.bounds, Rect(header.themeSwitchPlace()).apply { offset(at[0], at[1]) })
    }

    /** The labels of the controls in [parent], in order, as a screen reader finds them. */
    private fun described(parent: View) = UiNodes.all(parent).map { it.description }

    private fun tap(parent: View, description: String) =
        assertTrue(description, UiNodes.find(parent, description)!!.click())

    @Test fun theHomeRowHasTheThemeSwitchSearchAndMenu() {
        val brand = page { header.addBrand(it) }
        assertEquals(listOf("Coinfolio"), UiNodes.texts(brand).map { it.value })
        val expected = if (theme.dark) "Включить светлую тему" else "Включить тёмную тему"
        assertEquals(listOf(expected, "Поиск активов", "Действия портфеля"), described(brand))
        assertTrue("Every one is a button", UiNodes.all(brand).all { it.button })
        assertSame("The switch is drawn in the page", brand, header.themeSwitchView()!!.parent)
        assertSwitchPlace(brand, expected)
        tap(brand, expected)
        tap(brand, "Поиск активов")
        assertEquals(listOf("theme", "search"), calls)
    }

    @Test fun aRowInAPageDrawnAsOneComposeViewSaysWhereItsThemeSwitchIs() {
        home = false
        subpage = true
        val brand = page { header.addBrand(it) }
        val expected = if (theme.dark) "Включить светлую тему" else "Включить тёмную тему"
        assertEquals(listOf(expected, EYE), described(brand))
        assertSwitchPlace(brand, expected)
        tap(brand, expected)
        assertEquals(listOf("theme"), calls)
    }

    @Test fun otherPagesAddTheEyeAndInnerPagesDropSearchAndMenu() {
        home = false
        assertEquals(listOf("Поиск активов", "Действия портфеля", EYE), described(page { header.addBrand(it) }).drop(1))
        subpage = true
        val inner = page { header.addBrand(it) }
        assertEquals(listOf(EYE), described(inner).drop(1))
        tap(inner, EYE)
        assertEquals(listOf("eye"), calls)
    }

    private companion object {
        /** What a screen reader says of the eye while amounts are shown. */
        const val EYE = "Скрыть все суммы"

        /** The room over a page's parts, so its row is not at the corner of the screen. */
        const val TOP_DP = 24

        /** The picture over the sign-in form: its height and the room over it. */
        const val PICTURE_DP = 128
        const val PICTURE_GAP_DP = 4
    }

    @Test fun signedOutTheRowHasOnlyTheThemeSwitch() {
        signed = false
        assertEquals(1, described(page { header.addBrand(it) }).size)
    }

    @Test fun theMenuRunsTheChosenActionForTheSameSession() {
        val expected = listOf("history", "refresh", "excel", "export", "import", "trades", "settings")
        for (index in expected.indices) {
            val menu = menu()
            choose(menu, index)
            assertFalse("A choice closes the menu", menu.isShowing)
        }
        assertEquals(expected, calls.filter { !it.startsWith("check") })
        assertTrue(calls.contains("check alice 7"))
    }

    @Test fun aMenuChoiceAfterTheAccountChangedDoesNothing() {
        val menu = menu()
        session = false
        choose(menu, 0)
        assertEquals(listOf("check alice 7"), calls)
    }

    @Test fun theMenuOffersWhatCanBeDoneWithThePortfolioAndClosingItDoesNothing() {
        val menu = menu()

        assertEquals("drawn by Compose", "KitDialog", menu.javaClass.simpleName)
        assertEquals(
            listOf("Портфель", listOf("История портфеля", "Обновить цены", "Экспорт в Excel", "Экспорт JSON",
                "Импорт JSON", "Импорт сделок (CSV)", "Настройки"), "Закрыть", false),
            offered(menu),
        )
        assertTrue(UiDialogs.negative(menu).press())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(menu.isShowing)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun theMenuIsOfferedInEnglish() {
        AppLanguage.use(true)

        assertEquals(
            listOf("Portfolio", listOf("Portfolio history", "Refresh prices", "Export to Excel", "Export JSON",
                "Import JSON", "Import trades (CSV)", "Settings"), "Close", false),
            offered(menu()),
        )
    }

    @Test fun anInnerPageHasABackButtonAndItsTitle() {
        val back = page { header.addBack(it, "Биржи") }
        assertEquals(listOf("Назад"), described(back))
        assertEquals("Shown in the app's language", listOf(shownText("Биржи")), UiNodes.texts(back).map { it.value })
        tap(back, "Назад")
        assertEquals(listOf("back"), calls)
    }

    /**
     * Over the sign-in form: a picture as wide as the page, 128dp high and 4dp under what is over it, filled by an
     * artwork, with nothing to tap or hear.
     */
    @Test fun thePictureIsAnArtworkAcrossThePage() {
        val picture = page { header.addPicture(it) }
        val at = IntArray(2).also { picture.getLocationOnScreen(it) }
        val top = at[1] + kit.dp(TOP_DP) + kit.dp(PICTURE_GAP_DP)
        val whole = Rect(at[0], top, at[0] + picture.width, top + kit.dp(PICTURE_DP))
        val drawn = UiNodes.tagged(picture, LivingArt.TAG)
        assertEquals("As wide as the page, 128dp high, 4dp under the top", listOf(whole), drawn)
        assertEquals("Nothing to tap", emptyList<UiNodes.Node>(), UiNodes.all(picture))
        assertEquals("Nothing said", emptyList<String>(), UiNodes.descriptions(picture))
    }
}
